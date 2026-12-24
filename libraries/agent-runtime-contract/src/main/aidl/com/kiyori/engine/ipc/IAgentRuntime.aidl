package com.kiyori.engine.ipc;

import android.os.ParcelFileDescriptor;
import com.kiyori.engine.ipc.ClientHello;
import com.kiyori.engine.ipc.RuntimeHello;
import com.kiyori.engine.ipc.RuntimeOpenSpec;
import com.kiyori.engine.ipc.RuntimeChannel;

interface IAgentRuntime {
    RuntimeHello hello(in ClientHello client);
    RuntimeChannel open(in RuntimeOpenSpec spec, in ParcelFileDescriptor oneShotAuth);
    void close(String sessionId, long hostEpoch);
    void stop(String sessionId, long hostEpoch);
    // 1.2 append-only sandbox storage governance. Clients must check hello capability "sandbox_storage_v1".
    String inspectSandboxStorage(long hostEpoch);
    @nullable ParcelFileDescriptor openSandboxFile(long hostEpoch, String bucketId, String relativePath);
    String deleteSandboxFile(long hostEpoch, String bucketId, String relativePath);
    String cleanupSandboxStorage(long hostEpoch, String bucketIdsJson, long olderThanMs);
    // 1.3 append-only directory-level sandbox filesystem. Clients must check hello capability "sandbox_fs_v2".
    String listSandboxDir(long hostEpoch, String virtualPath);
    String statSandboxPath(long hostEpoch, String virtualPath);
    @nullable ParcelFileDescriptor openSandboxPath(long hostEpoch, String virtualPath, String mode);
    String mkdirSandboxDir(long hostEpoch, String virtualPath);
    String renameSandboxPath(long hostEpoch, String fromPath, String toPath);
    String deleteSandboxPath(long hostEpoch, String virtualPath, boolean recursive);
}
