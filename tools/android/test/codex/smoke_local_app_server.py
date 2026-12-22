"""Run a real pinned Codex app-server against a loopback Responses fixture, without user credentials."""
import argparse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import queue
import subprocess
import tempfile
import threading
import uuid


class Model(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_POST(self):
        if self.path != "/v1/responses" or self.headers.get("Authorization") != "Bearer local-test":
            self.send_error(403)
            return
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        # The code-mode profile adds only exec/wait. No raw shell or filesystem tools.
        expected = {("namespace", "kiyori"), ("namespace", "message_user")}
        if self.server.host_test:
            expected |= {("custom", "exec"), ("function", "wait")}
        tools = {(tool["type"], tool.get("name")) for tool in body["tools"] if tool["type"] != "web_search"}
        assert ("namespace", "kiyori") in tools and tools <= expected, tools
        if self.server.host_test:
            assert ("custom", "exec") in tools
        assert any(tool["type"] == "web_search" for tool in body["tools"]) == (len(self.server.history_lengths) < 2)
        assert any(
            part.get("type") == "input_image" and part.get("image_url", "").startswith("data:image/png;base64,")
            for item in body["input"] if item.get("role") == "user" for part in item["content"]
        )
        if len(self.server.history_lengths) == 1:
            last = body["input"][-1]
            if self.server.host_test:
                assert last["type"] == "custom_tool_call_output" and last["output"][-1]["text"] == "42"
            else:
                assert last["type"] == "function_call_output" and last["output"] == "local success"
        if body["store"] is not False or body["stream"] is not True:
            self.send_error(400, "Unexpected tools or persistence settings")
            return
        self.server.history_lengths.append(len(body["input"]))
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.end_headers()
        item_id = "msg_" + uuid.uuid4().hex
        item = dict(id=item_id, type="message", role="assistant", content=[])
        response = dict(id="resp_" + uuid.uuid4().hex, status="in_progress")

        def emit(kind, **fields):
            body = json.dumps(dict(type=kind, **fields))
            self.wfile.write(f"event: {kind}\ndata: {body}\n\n".encode())
            self.wfile.flush()

        emit("response.created", response=response)
        if len(self.server.history_lengths) == 1:
            item = dict(type="function_call", name="kiyori_memory", namespace="kiyori", arguments='{"query":"test"}', call_id="call_local", id="fc_local")
            if self.server.host_test:
                item = dict(type="custom_tool_call", name="exec", input="text(20+22)", call_id="call_local", id="ct_local")
            emit("response.output_item.added", output_index=0, item=item)
            emit("response.output_item.done", output_index=0, item=item)
            response.update(status="completed", output=[item])
            emit("response.completed", response=response)
            return
        emit("response.output_item.added", output_index=0, item=item)
        emit("response.output_text.delta", item_id=item_id, output_index=0, content_index=0, delta="hello\nworld")
        item.update(status="completed", content=[dict(type="output_text", text="hello\nworld")])
        emit("response.output_item.done", output_index=0, item=item)
        response.update(status="completed", output=[item])
        emit("response.completed", response=response)


def run(cli, home, port, existing=None):
    env = {key: os.environ[key] for key in ("SYSTEMROOT", "WINDIR", "PATH") if key in os.environ}
    env.update(CODEX_HOME=str(home), HOME=str(home), USERPROFILE=str(home), TMP=str(home),
               TEMP=str(home), ACCESS_TOKEN="local-test")
    provider = "model_providers.openai_chatgpt_plan."
    args = [cli, "app-server", "--listen", "stdio://", "-c", 'model_provider="openai_chatgpt_plan"']
    for k, v in {"name": "ChatGPT plan", "base_url": f"http://127.0.0.1:{port}/v1", "env_key": "ACCESS_TOKEN",
                 "wire_api": "responses", "requires_openai_auth": False, "supports_websockets": False,
                 "request_max_retries": 0, "stream_max_retries": 0}.items():
        args += ["-c", provider + k + "=" + json.dumps(v)]
    with subprocess.Popen(args, env=env, cwd=home, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                          stderr=subprocess.DEVNULL) as process:
        events = queue.Queue()

        def reader():
            for line in process.stdout:
                events.put(json.loads(line))
            events.put(None)

        thread = threading.Thread(target=reader, daemon=True)
        thread.start()
        seen = []

        def request(method, params, number=None):
            payload = dict(method=method, params=params)
            if number:
                payload["id"] = number
            process.stdin.write(json.dumps(payload).encode() + b"\n")
            process.stdin.flush()
            while number:
                event = events.get(timeout=30)
                if event is None:
                    raise RuntimeError("app-server EOF")
                if event.get("id") == number:
                    if "error" in event:
                        raise RuntimeError((method, event["error"]))
                    return event["result"]
                if "method" in event:
                    seen.append(event["method"])

        try:
            request("initialize", {"clientInfo": dict(name="Kiyori", title="Kiyori", version="0.1.0"), "capabilities":dict(experimentalApi=True)}, 1)
            request("initialized", {})
            config = dict(web_search="disabled" if existing else "live")
            tools = [dict(namespace="kiyori",name="kiyori_memory",description="Search memories",deferLoading=False,inputSchema=dict(type="object",properties=dict(query=dict(type="string")),required=["query"],additionalProperties=False))]
            if existing:
                result = request("thread/resume", {"threadId": existing, "config": config, "excludeTurns": True}, 2)
            else:
                result = request("thread/start", dict(config=config, dynamicTools=tools, allowProviderModelFallback=False, model="gpt-5.4", approvalPolicy="on-request", sandbox="read-only"), 2)
            assert result["model"] == "gpt-5.4" and result["modelProvider"] == "openai_chatgpt_plan"
            assert not result["thread"].get("turns")
            tid = result["thread"]["id"]
            assert not existing or tid == existing
            turn = request("turn/start", dict(threadId=tid, model="gpt-5.4", input=[dict(type="text", text="test"),dict(type="image",url="data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAAEUlEQVR4nGNgGAWjYBQwQAEAAxAAAXyL/2UAAAAASUVORK5CYII=")]), 3)
            while True:
                event = events.get(timeout=30)
                if not event:
                    raise RuntimeError("unexpected EOF")
                method = event.get("method")
                seen.append(method)
                if method == "item/tool/call":
                    p = event["params"]
                    assert p["threadId"] == tid and p["turnId"] == turn["turn"]["id"]
                    assert p["namespace"] == "kiyori" and p["tool"] == "kiyori_memory"
                    assert p["arguments"] == {"query": "test"}
                    reply = dict(success=True, contentItems=[dict(type="inputText", text="local success")])
                    process.stdin.write(json.dumps(dict(id=event["id"], result=reply)).encode() + b"\n")
                    process.stdin.flush()
                if method == "turn/completed":
                    finished = event["params"]["turn"]
                    assert finished["id"] == turn["turn"]["id"]
                    assert finished["status"] == "completed", finished["status"]
                    assert seen.count("turn/started") == 1
                    assert "item/agentMessage/delta" in seen and "item/completed" in seen
                    print("resume" if existing else "start", "completed", len(seen), "notifications")
                    return tid
        finally:
            process.stdin.close()
            try:
                process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                process.kill()
            thread.join(5)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("cli", type=Path)
    parser.add_argument("--code-host", action="store_true", help="Exercise the real JS host with an isolated code_mode override")
    args = parser.parse_args()
    cli = args.cli.resolve(strict=True)
    work = Path("build/work")
    work.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=work) as tmp, ThreadingHTTPServer(("127.0.0.1", 0), Model) as model:
        home = Path(tmp).resolve()
        policy = Path("apps/codex-runtime/src/main/assets/codex/policy.toml")
        model.host_test = args.code_host
        contents = policy.read_bytes()
        if model.host_test:
            contents = contents.replace(b"[features]", b"[features]\ncode_mode = true")
        (home / "config.toml").write_bytes(contents)
        version = json.loads(Path("config/agent-runtimes/codex.lock.json").read_text("utf-8"))["cli"]["version"]
        assert subprocess.check_output([cli, "--version"], text=True).strip() == f"codex-cli {version}"
        model.history_lengths = []
        threading.Thread(target=model.serve_forever, daemon=True).start()
        try:
            tid = run(cli, home, model.server_port)
            run(cli, home, model.server_port, tid)
            first, _, resumed = model.history_lengths
            assert resumed > first
            print("Verified", "JS host" if model.host_test else "dynamic tool", "image, search switch, history", first, "->", resumed)
        finally:
            model.shutdown()


if __name__ == "__main__":
    main()
