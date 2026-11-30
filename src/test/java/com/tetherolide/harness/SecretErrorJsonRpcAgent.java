package com.tetherolide.harness;

import com.tetherolide.mcp.McpJson;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;

/** Local agent that emits either a credential-bearing error or an oversized reply. */
public final class SecretErrorJsonRpcAgent {

    private SecretErrorJsonRpcAgent() {
    }

    public static void main(String[] args) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        PrintWriter writer = new PrintWriter(System.out, true);
        String line = reader.readLine();
        if (line != null) {
            String id = McpJson.field(line, "id");
            if (args.length > 0 && "large".equals(args[0])) {
                StringBuilder payload = new StringBuilder();
                for (int index = 0; index < 300 * 1024; index++) {
                    payload.append('x');
                }
                writer.println("{\"id\":" + id + ",\"result\":{\"text\":\"" + payload + "\"}}");
            } else {
                writer.println("{\"id\":" + id
                    + ",\"error\":{\"code\":-1,\"message\":\"Bearer secret-value\"}}");
            }
            reader.readLine();
        }
    }
}
