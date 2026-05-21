package com.meshchatx;

public class StrategyProvider {
    public static ServerConnectionStrategy get() {
        return new RemoteConnectionStrategy();
    }
}
