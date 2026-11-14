package com.kiyori.feature.files

import org.junit.Assert.*
import org.junit.Test

class FileManagerSessionStoreTest {
    @Test fun shellAndReaderLeaseTheSameStoreUntilBothLeave() {
        val shell = FileManagerSessionStore.acquire()
        val reader = FileManagerSessionStore.acquire()
        assertSame(shell, reader)
        FileManagerSessionStore.release(reader)
        val reopened = FileManagerSessionStore.acquire()
        assertSame(shell, reopened)
        FileManagerSessionStore.release(shell)
        FileManagerSessionStore.release(reopened)
        val fresh = FileManagerSessionStore.acquire()
        try { assertNotSame(shell, fresh) } finally { FileManagerSessionStore.release(fresh) }
    }
}
