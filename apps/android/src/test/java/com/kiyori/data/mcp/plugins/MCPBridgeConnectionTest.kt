package com.kiyori.data.mcp.plugins

import java.net.InetAddress
import java.net.ProtocolException
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MCPBridgeConnectionTest {
    private fun listener() = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).apply {
        soTimeout = 5000
    }

    private fun openConnection(port: Int) = MCPBridgeConnection("127.0.0.1", port) { error ->
        throw AssertionError("Could not close test socket", error)
    }

    @Test
    fun `exchange writes one JSON line and parses the response`() = runBlocking {
        withServer(handler = { reader, writer ->
            val request = reader.readLine()
            assertNotNull(request)
            assertEquals("list", JSONObject(request).getString("command"))
            writer.println(JSONObject().put("success", true).toString())
            writer.flush()
        }, client = { port ->
            openConnection(port).use { connection ->
                val response = connection.exchange(JSONObject().put("command", "list"))
                assertTrue(response.getBoolean("success"))
            }
        })
    }

    @Test
    fun `one connection can exchange multiple commands in order`() = runBlocking {
        withServer(handler = { reader, writer ->
            repeat(2) {
                val request = JSONObject(reader.readLine())
                writer.println(JSONObject().put("sequence", request.getInt("sequence")).toString())
                writer.flush()
            }
        }, client = { port ->
            openConnection(port).use { connection ->
                assertEquals(1, connection.exchange(JSONObject().put("sequence", 1)).getInt("sequence"))
                assertEquals(2, connection.exchange(JSONObject().put("sequence", 2)).getInt("sequence"))
            }
        })
    }

    @Test
    fun `a delayed duplicate reply cannot satisfy the next command on a reused socket`() = runBlocking {
        withServer(handler = { reader, writer ->
            val first = JSONObject(reader.readLine())
            val reply = JSONObject().put("id", first.get("id")).put("success", true)
            writer.println(reply)
            assertEquals("second", JSONObject(reader.readLine()).getString("id"))
            writer.println(reply)
        }, client = { port ->
            openConnection(port).use { connection ->
                assertTrue(connection.exchange(JSONObject().put("id", "first")).getBoolean("success"))
                val error = assertThrows(ProtocolException::class.java) {
                    runBlocking { connection.exchange(JSONObject().put("id", "second")) }
                }
                assertEquals("MCP_RESPONSE_ID_MISMATCH", error.message)
                assertTrue(!connection.canReuse("127.0.0.1", port))
            }
        })
    }

    @Test
    fun `missing null or coerced response ids cannot confirm a numbered command`() = runBlocking {
        for (response in listOf("{}", """{"id":null}""", """{"id":7}""", """{"id":" 7"}""")) {
            withServer(handler = { reader, writer ->
                reader.readLine()
                writer.println(response)
            }, client = { port ->
                openConnection(port).use { connection ->
                    assertThrows(ProtocolException::class.java) {
                        runBlocking { connection.exchange(JSONObject().put("id", "7")) }
                    }
                    assertTrue(!connection.canReuse("127.0.0.1", port))
                }
            })
        }
    }

    @Test
    fun `explicit invalid ids are rejected before connect`() = runBlocking {
        listener().use { server ->
            for (id in listOf(JSONObject.NULL, 7, "", " ")) {
                openConnection(server.localPort).use { connection ->
                    val error = assertThrows(ProtocolException::class.java) {
                        runBlocking { connection.exchange(JSONObject().put("id", id)) }
                    }
                    assertEquals("MCP_INVALID_COMMAND_ID", error.message)
                }
            }
            server.soTimeout = 150
            assertThrows(SocketTimeoutException::class.java) { server.accept().close() }
        }
        Unit
    }

    @Test
    fun `matching error reply remains observable and does not poison subsequent success`() = runBlocking {
        withServer(handler = { reader, writer ->
            for (success in listOf(false, true)) {
                val request = JSONObject(reader.readLine())
                writer.println(JSONObject().put("id", request.get("id")).put("success", success))
            }
        }, client = { port ->
            openConnection(port).use { connection ->
                for (success in listOf(false, true)) {
                    val result = connection.exchange(JSONObject().put("id", "请求😀-$success"))
                    assertEquals(success, result.getBoolean("success"))
                }
            }
        })
    }

    @Test
    fun `EOF is surfaced and the connection becomes closed`() = runBlocking {
        withServer(handler = { reader, _ ->
            reader.readLine()
        }, client = { port ->
            val connection = openConnection(port)
            assertThrows(Exception::class.java) {
                runBlocking { connection.exchange(JSONObject().put("command", "list")) }
            }
            assertTrue(!connection.canReuse("127.0.0.1", port))
            connection.close()
        })
    }

    @Test
    fun `read timeout closes one submitted command without retry`() = runBlocking {
        withServer(handler = { reader, _ ->
            assertEquals("sent", JSONObject(reader.readLine()).getString("id"))
            assertEquals(null, reader.readLine())
        }, client = { port ->
            MCPBridgeConnection("127.0.0.1", port, readTimeoutMs = 150) { throw AssertionError(it) }.use { connection ->
                assertThrows(SocketTimeoutException::class.java) {
                    runBlocking { connection.exchange(JSONObject().put("id", "sent")) }
                }
                assertTrue(!connection.canReuse("127.0.0.1", port))
            }
        })
    }

    @Test
    fun `cancellation closes the socket and interrupts a blocked read`() = runBlocking {
        val server = listener()
        val accepted = CountDownLatch(1)
        val serverJob = async(Dispatchers.IO) {
            server.use { listener ->
                listener.accept().use { socket ->
                    socket.soTimeout = 5000
                    val reader = socket.getInputStream().bufferedReader()
                    assertNotNull(reader.readLine())
                    accepted.countDown()
                    assertEquals(null, reader.readLine())
                }
            }
        }
        val connection = openConnection(server.localPort)
        val pending = async(Dispatchers.IO) {
            connection.exchange(JSONObject().put("command", "list"))
        }
        assertTrue(accepted.await(5, TimeUnit.SECONDS))
        pending.cancelAndJoin()
        serverJob.await()
        assertTrue(!connection.canReuse("127.0.0.1", server.localPort))
        connection.close()
    }

    private suspend fun withServer(
        handler: (java.io.BufferedReader, java.io.PrintWriter) -> Unit,
        client: suspend (Int) -> Unit,
    ) {
        withContext(Dispatchers.IO) {
            listener().use { server ->
                val serverJob = async {
                    server.accept().use { socket ->
                        socket.soTimeout = 5000
                        val reader = socket.getInputStream().bufferedReader()
                        val writer = java.io.PrintWriter(socket.getOutputStream(), true)
                        handler(reader, writer)
                    }
                }
                client(server.localPort)
                serverJob.await()
            }
        }
    }
}
