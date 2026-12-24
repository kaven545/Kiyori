package com.kiyori.engine.ipc;

import android.os.ParcelFileDescriptor;
import com.kiyori.engine.ipc.antigravity.AntigravityClientHello;
import com.kiyori.engine.ipc.antigravity.AntigravitySessionHello;
import com.kiyori.engine.ipc.antigravity.AntigravityCatalogResult;
import com.kiyori.engine.ipc.antigravity.AntigravityTurnOpenSpec;
import com.kiyori.engine.ipc.antigravity.AntigravityTurnChannel;

interface IAntigravitySession {
    AntigravitySessionHello hello(in AntigravityClientHello client);
    AntigravityCatalogResult probeCatalog(int relayPort, String relaySecret, long expectedHostEpoch);
    AntigravityTurnChannel openTurn(in AntigravityTurnOpenSpec spec);
    void closeTurn(String channelId, long hostEpoch);
    void stopTurn(String channelId, long hostEpoch);
    // 1.1 append-only. Clients must check the corresponding hello capabilities.
    String readQuota(int relayPort, String relaySecret, long expectedHostEpoch, String registrationId, long grantEpoch);
    @nullable ParcelFileDescriptor openImage(String channelId, long hostEpoch, String sessionId, String path);
    // 1.2 append-only sandbox storage governance. Clients must check hello capability "sandbox_storage_v1".
    String inspectSandboxStorage(long hostEpoch);
    @nullable ParcelFileDescriptor openSandboxFile(long hostEpoch, String bucketId, String relativePath);
    String deleteSandboxFile(long hostEpoch, String bucketId, String relativePath);
    String cleanupSandboxStorage(long hostEpoch, String bucketIdsJson, long olderThanMs);
}
