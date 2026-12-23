package com.kiyori.antigravityruntime;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;

/** Offline subprocess fixture with newline-framed requests and no model endpoint. */
public final class FakeCli {
    public static void main(String[] args) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        File signedIn = new File(System.getenv("HOME"), "fake-login");
        switch (String.join(" ", args)) {
            case "--version":
                System.out.println("test");
                break;
            case "login --status":
                System.exit(signedIn.isFile() ? 0 : 1);
                break;
            case "login --no-browser":
                System.err.println("https://accounts.google.com/?sample");
                if (!"fake-code".equals(in.readLine()) || !signedIn.createNewFile()) System.exit(2);
                break;
            case "acp":
                if (!in.readLine().contains("\"initialize\"")) System.exit(3);
                System.out.println("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"protocolVersion\":1,\"agentCapabilities\":{}}}");
                String request = in.readLine();
                if (request != null) {
                    if (!request.contains("session/new") || !signedIn.isFile()) System.exit(4);
                    System.out.println("{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"sessionId\":\"test\"}}");
                    if (in.readLine() != null) System.exit(5);
                }
                break;
            default:
                System.exit(6);
        }
    }
}
