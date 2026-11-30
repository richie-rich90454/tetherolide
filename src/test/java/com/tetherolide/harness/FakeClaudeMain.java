package com.tetherolide.harness;

/** Deterministic fake Claude Code CLI that emits bounded JSON lines. */
public final class FakeClaudeMain {

    private static final int LINE_COUNT = 26220;

    private FakeClaudeMain() {
    }

    public static void main(String[] args) throws Exception {
        String prompt = "";
        for (int index = 0; index < args.length - 1; index++) {
            if ("-p".equals(args[index])) {
                prompt = args[index + 1];
            }
        }
        if ("exit-error".equals(prompt)) {
            System.out.println("{\"type\":\"result\",\"is_error\":true}");
            System.out.flush();
            System.exit(7);
        }
        if ("hang".equals(prompt)) {
            System.out.println("{\"type\":\"assistant\",\"text\":\"waiting\"}");
            System.out.flush();
            Thread.sleep(3000);
            return;
        }
        if ("lots".equals(prompt)) {
            StringBuilder line = new StringBuilder();
            for (int index = 0; index < 9; index++) {
                line.append('z');
            }
            for (int index = 0; index < LINE_COUNT; index++) {
                System.out.println(line);
            }
            return;
        }
        System.out.println("{\"type\":\"assistant\",\"text\":\"" + prompt + "\"}");
        System.out.println("{\"type\":\"result\",\"is_error\":false}");
    }
}
