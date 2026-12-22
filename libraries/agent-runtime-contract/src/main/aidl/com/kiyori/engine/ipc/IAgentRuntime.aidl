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
}
