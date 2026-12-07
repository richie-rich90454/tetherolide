package com.tetherolide.tool;

/**
 * Child process used by terminal tests; has no dependency on the main code.
 * Modes: env NAME, cwd, sleep MILLIS, flood BYTES, first-then-sleep MILLIS, exit CODE.
 */
public final class ProcessProbe {

    private ProcessProbe() {
    }

    public static void main(String[] arguments) throws Exception {
        if (arguments.length == 0) {
            System.out.println("probe");
            return;
        }
        String mode = arguments[0];
        if ("env".equals(mode)) {
            String value = System.getenv(arguments[1]);
            System.out.println(value == null ? "<missing>" : value);
        } else if ("cwd".equals(mode)) {
            System.out.println(new java.io.File(".").getCanonicalPath());
        } else if ("sleep".equals(mode)) {
            Thread.sleep(Long.parseLong(arguments[1]));
            System.out.println("woke");
        } else if ("flood".equals(mode)) {
            int bytes = Integer.parseInt(arguments[1]);
            char[] chunkArray = new char[1000];
            for (int index = 0; index < chunkArray.length; index++) {
                chunkArray[index] = 'x';
            }
            String chunk = new String(chunkArray);
            int written = 0;
            while (written < bytes) {
                System.out.print(chunk);
                written = written + chunk.length();
            }
            System.out.flush();
        } else if ("first-then-sleep".equals(mode)) {
            System.out.println("first");
            System.out.flush();
            Thread.sleep(Long.parseLong(arguments[1]));
            System.out.println("second");
        } else if ("exit".equals(mode)) {
            System.exit(Integer.parseInt(arguments[1]));
        } else {
            System.err.println("unknown probe mode: " + mode);
            System.exit(2);
        }
    }
}
