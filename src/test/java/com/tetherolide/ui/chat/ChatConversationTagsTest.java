package com.tetherolide.ui.chat;

import com.tetherolide.domain.Conversation;
import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards tag parsing, metadata merging, and tag filtering. */
public class ChatConversationTagsTest {

    @Test
    public void parseTrimsDedupesAndDropsEmptyTags() {
        ArrayList<String> tags = ConversationTags.parse("alpha, beta ,,  ALPHA , gamma");
        Assertions.assertEquals(3, tags.size());
        Assertions.assertEquals("alpha", tags.get(0));
        Assertions.assertEquals("beta", tags.get(1));
        Assertions.assertEquals("gamma", tags.get(2));
        Assertions.assertTrue(ConversationTags.parse(null).isEmpty());
    }

    @Test
    public void addAndRemoveAreCaseInsensitive() {
        ArrayList<String> tags = ConversationTags.addTag(new ArrayList<String>(), "Alpha");
        tags = ConversationTags.addTag(tags, "alpha");
        Assertions.assertEquals(1, tags.size());
        Assertions.assertTrue(ConversationTags.contains(tags, "ALPHA"));
        Assertions.assertTrue(ConversationTags.removeTag(tags, "aLpHa").isEmpty());
        Assertions.assertEquals(1, tags.size());
    }

    @Test
    public void addTagBoundsLengthAndCount() {
        StringBuilder longTag = new StringBuilder();
        for (int index = 0; index < 100; index++) {
            longTag.append('x');
        }
        ArrayList<String> tags = ConversationTags.addTag(new ArrayList<String>(),
            longTag.toString());
        Assertions.assertEquals(ConversationTags.MAX_TAG_CHARS, tags.get(0).length());
        for (int index = 0; index < ConversationTags.MAX_TAGS + 5; index++) {
            tags = ConversationTags.addTag(tags, "t" + index);
        }
        Assertions.assertEquals(ConversationTags.MAX_TAGS, tags.size());
    }

    @Test
    public void tagsRoundTripAndOtherMetadataIsPreserved() {
        String original = "{\"source\":\"import\",\"tags\":[\"old\"],\"nested\":{\"k\":1}}";
        String updated = ConversationTags.withTags(original,
            ConversationTags.parse("new, other"));
        Assertions.assertTrue(updated.contains("\"source\":\"import\""));
        Assertions.assertTrue(updated.contains("\"nested\""));
        ArrayList<String> tags = ConversationTags.tagsOf(updated);
        Assertions.assertEquals(2, tags.size());
        Assertions.assertEquals("new", tags.get(0));
        Assertions.assertEquals("other", tags.get(1));
        Assertions.assertEquals("new, other", ConversationTags.summarize(tags));
    }

    @Test
    public void clearingTagsKeepsTheRestOfTheMetadata() {
        String updated = ConversationTags.withTags("{\"source\":\"x\"}",
            new ArrayList<String>());
        Assertions.assertTrue(updated.contains("\"source\":\"x\""));
        Assertions.assertTrue(ConversationTags.tagsOf(updated).isEmpty());
    }

    @Test
    public void malformedMetadataReadsAsEmptyAndWritesTagsOnly() {
        Assertions.assertTrue(ConversationTags.tagsOf("not json").isEmpty());
        Assertions.assertTrue(ConversationTags.tagsOf(null).isEmpty());
        String written = ConversationTags.withTags("not json",
            ConversationTags.parse("kept"));
        Assertions.assertEquals("kept", ConversationTags.tagsOf(written).get(0));
    }

    @Test
    public void tagFilterIsEmptyPassThroughOrCaseInsensitiveMatch() {
        Conversation conversation = new Conversation();
        conversation.setMetadataJson(ConversationTags.withTags("{}",
            ConversationTags.parse("Work")));
        Assertions.assertTrue(ConversationTags.matchesTagFilter(conversation, ""));
        Assertions.assertTrue(ConversationTags.matchesTagFilter(conversation, "work"));
        Assertions.assertFalse(ConversationTags.matchesTagFilter(conversation, "home"));
        Assertions.assertFalse(ConversationTags.matchesTagFilter(null, "work"));
    }
}
