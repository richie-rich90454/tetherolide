package com.tetherolide.tool;

import java.io.ByteArrayInputStream;
import java.util.Arrays;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies that process output is bounded and truncation is reported. */
public final class OutputDrainerTest {

    @Test
    public void oversizedOutputIsCappedAndMarkedTruncated() throws Exception {
        byte[] data = new byte[300000];
        Arrays.fill(data, (byte) 'x');
        OutputDrainer drainer = new OutputDrainer(new ByteArrayInputStream(data),
            "tetherolide-drainer-test");
        drainer.start();
        drainer.join(5000L);

        Assertions.assertFalse(drainer.isAlive());
        Assertions.assertTrue(drainer.isTruncated());
        Assertions.assertEquals(256 * 1024, drainer.text().length());
    }

    @Test
    public void smallOutputIsNotMarkedTruncated() throws Exception {
        byte[] data = "short output".getBytes("UTF-8");
        OutputDrainer drainer = new OutputDrainer(new ByteArrayInputStream(data),
            "tetherolide-drainer-small");
        drainer.start();
        drainer.join(5000L);

        Assertions.assertFalse(drainer.isAlive());
        Assertions.assertFalse(drainer.isTruncated());
        Assertions.assertEquals("short output", drainer.text());
    }
}
