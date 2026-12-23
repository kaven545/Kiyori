package com.kiyori.engine.ipc;
import com.kiyori.engine.ipc.IAntigravityEvents;

interface IAntigravityRuntime {
    boolean start(String action, int port, String secret, IAntigravityEvents events);
    boolean submit(IAntigravityEvents events, String code);
    void cancel(IAntigravityEvents events);
}
