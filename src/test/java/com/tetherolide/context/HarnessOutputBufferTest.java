package com.tetherolide.context;

import com.tetherolide.ui.integrations.HarnessRunPanel.BoundedOutput;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies the harness log bounds its text and coalesces UI updates. */
public class HarnessOutputBufferTest {

    @Test
    public void onlyTheFirstAppendOfABurstRequestsARender() {
        BoundedOutput output = new BoundedOutput(1000);
        for (int index = 0; index < 100; index++) {
            boolean requested = output.append("line " + index + "\n");
            Assertions.assertEquals(index == 0, requested, "append " + index);
        }
        String text = output.take();
        Assertions.assertTrue(text.contains("line 0"));
        Assertions.assertTrue(text.contains("line 99"));
    }

    @Test
    public void textIsBoundedToTheMostRecentCharacters() {
        BoundedOutput output = new BoundedOutput(10);
        output.append("abcdefghij");
        output.append("KLMNOP");
        Assertions.assertEquals("ghijKLMNOP", output.take());
    }

    @Test
    public void takeReleasesThePendingFlagForTheNextBurst() {
        BoundedOutput output = new BoundedOutput(100);
        Assertions.assertTrue(output.append("first"));
        Assertions.assertFalse(output.append("second"));
        Assertions.assertEquals("firstsecond", output.take());
        Assertions.assertTrue(output.append("third"));
        Assertions.assertEquals("firstsecondthird", output.take());
    }
}
