package com.kiyori.engine.ipc;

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
}
