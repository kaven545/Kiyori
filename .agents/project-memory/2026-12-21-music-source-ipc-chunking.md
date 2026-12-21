# 2026-12-21 音乐隔离服务 IPC 分片传输修复

## 根因

- `MusicSourceClient` 原先通过 Android `Messenger` 的 `Bundle.putString` 将音源脚本、HTTP 响应与轮询状态以单次 oneway Binder 事务发送到 `:music_script` 隔离进程。
- Android `Parcel.writeString` 按 UTF-16（2 字节/字符）编码字符串，而 oneway Binder 异步缓冲区仅约 `508 KiB`；当 LX 脚本超过 ~250 KiB（如 `ikun v5` 约 `288 KiB` UTF-8 → `589,996` 字节 Parcel）时，触发 `TransactionTooLargeException`（`error: -28 No space left on device`），被 `MusicSourceClient` 捕获为 `RemoteException` 并上报「音源隔离服务未能启动或已断开」。

## 修复方案

- 新增 `MusicSourceIpc` / `MusicSourceIpcAssembler`：将 `MusicSourceClient` ↔ `MusicSourceService` 双向 IPC 统一改为 `<= 64 KiB` UTF-8 `ByteArray` 分片与逐片确认（`MSG_UPLOAD_CHUNK`/`MSG_UPLOAD_ACK` 与 `MSG_STATE_CHUNK`/`MSG_PULL_STATE_CHUNK`），覆盖 512 KiB 脚本与 1 MiB 载荷。
- `MusicSourceService` 改用 `QuickJsNativeRuntime.callFunction`（`JS_ParseJSON`）调用 `__musicConfigure`/`__musicLockdown`/`__musicReply`/`__musicAction`/`__musicPoll`，单步 watchdog 调整为 12 秒以适配高复杂度 VM 混淆脚本在 QuickJS 解释器下的执行耗时。

## 适用场景

后续排查 `:music_script` 隔离进程 `CONNECTION`/`RESPONSE` 异常、扩大脚本/响应载荷上限或修改音乐隔离服务 IPC 协议时优先对照本记录。
