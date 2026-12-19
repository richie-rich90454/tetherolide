package com.tetherolide.storage;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.domain.ConversationCollection;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies conversation-wide sidebar search across titles, messages, filters, and pages. */
public final class ConversationSearchRepositoryTest {

    @TempDir
    Path directory;

    private Database database;
    private ConversationRepository conversations;

    @BeforeEach
    public void setUp() {
        this.database = new Database(this.directory);
        this.database.migrate();
        this.conversations = new ConversationRepository(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
    }

    @Test
    public void messageTextHitIsFoundBeyondTheFirstPage() {
        Conversation newest = this.conversation("Newest", 3000L, false, false);
        Conversation middle = this.conversation("Middle", 2000L, false, false);
        Conversation oldest = this.conversation("Oldest", 1000L, false, false);
        this.message(newest, "shared treasure", 3000L);
        this.message(middle, "shared treasure", 2000L);
        this.message(oldest, "shared treasure", 1000L);

        List<Conversation> firstPage = this.search(2, 0, "treasure", null, null, null);
        Assertions.assertEquals(2, firstPage.size());
        Assertions.assertEquals(newest.getId(), firstPage.get(0).getId());
        Assertions.assertEquals(middle.getId(), firstPage.get(1).getId());

        List<Conversation> secondPage = this.search(2, 2, "treasure", null, null, null);
        Assertions.assertEquals(1, secondPage.size());
        Assertions.assertEquals(oldest.getId(), secondPage.get(0).getId());
    }

    @Test
    public void titleHitMatchesWithoutMessages() {
        Conversation titled = this.conversation("Quarterly report", 1000L, false, false);
        this.conversation("Unrelated", 2000L, false, false);

        List<Conversation> hits = this.search(10, 0, "quarterly", null, null, null);
        Assertions.assertEquals(1, hits.size());
        Assertions.assertEquals(titled.getId(), hits.get(0).getId());
    }

    @Test
    public void everyTermMustAppearInOneMessageOrTheTitle() {
        Conversation split = this.conversation("Split", 2000L, false, false);
        this.message(split, "alpha", 2000L);
        this.message(split, "beta", 2000L);
        Conversation together = this.conversation("Together", 1000L, false, false);
        this.message(together, "alpha beta", 1000L);

        List<Conversation> hits = this.search(10, 0, "alpha beta", null, null, null);
        Assertions.assertEquals(1, hits.size());
        Assertions.assertEquals(together.getId(), hits.get(0).getId());
    }

    @Test
    public void filtersCombineWithCollectionAndQuery() {
        Conversation pinnedInCollection =
            this.conversation("Pinned in collection", 4000L, true, false);
        Conversation archivedInCollection =
            this.conversation("Archived in collection", 3000L, false, true);
        Conversation pinnedOutside =
            this.conversation("Pinned outside", 2000L, true, false);
        this.message(pinnedInCollection, "needle", 4000L);
        this.message(archivedInCollection, "needle", 3000L);
        this.message(pinnedOutside, "needle", 2000L);

        ConversationCollection collection = new ConversationCollection();
        collection.setName("Work");
        this.conversations.saveCollection(collection);
        this.conversations.addToCollection(collection.getId(), pinnedInCollection.getId());
        this.conversations.addToCollection(collection.getId(), archivedInCollection.getId());

        List<Conversation> pinned = this.search(10, 0, "needle", Boolean.TRUE, null,
            collection.getId());
        Assertions.assertEquals(1, pinned.size());
        Assertions.assertEquals(pinnedInCollection.getId(), pinned.get(0).getId());

        List<Conversation> archived = this.search(10, 0, "needle", null, Boolean.TRUE,
            collection.getId());
        Assertions.assertEquals(1, archived.size());
        Assertions.assertEquals(archivedInCollection.getId(), archived.get(0).getId());

        List<Conversation> inCollection = this.search(10, 0, "needle", null, null,
            collection.getId());
        Assertions.assertEquals(2, inCollection.size());
        Assertions.assertEquals(2, this.conversations.countSearchConversations(
            "needle", null, null, collection.getId()));
    }

    @Test
    public void pagesAreStableAndDisjoint() {
        for (int index = 0; index < 5; index++) {
            Conversation conversation = this.conversation("Topic " + index,
                1000L + index, false, false);
            this.message(conversation, "paging marker", 1000L + index);
        }

        List<Conversation> first = this.search(2, 0, "paging", null, null, null);
        List<Conversation> second = this.search(2, 2, "paging", null, null, null);
        List<Conversation> third = this.search(2, 4, "paging", null, null, null);
        Assertions.assertEquals(2, first.size());
        Assertions.assertEquals(2, second.size());
        Assertions.assertEquals(1, third.size());

        Set<UUID> ids = new HashSet<UUID>();
        this.addIds(ids, first);
        this.addIds(ids, second);
        this.addIds(ids, third);
        Assertions.assertEquals(5, ids.size());

        List<Conversation> firstAgain = this.search(2, 0, "paging", null, null, null);
        Assertions.assertEquals(this.ids(first), this.ids(firstAgain));
    }

    @Test
    public void blankQueryEqualsList() {
        Conversation first = this.conversation("First", 1000L, false, false);
        this.conversation("Second", 2000L, false, false);

        Assertions.assertEquals(this.ids(this.conversations.list(10, 0)),
            this.ids(this.search(10, 0, "", null, null, null)));
        Assertions.assertEquals(this.ids(this.conversations.list(10, 0)),
            this.ids(this.search(10, 0, null, null, null, null)));
        Assertions.assertEquals(this.ids(this.conversations.list(10, 0)),
            this.ids(this.search(10, 0, "   ", null, null, null)));

        ConversationCollection collection = new ConversationCollection();
        collection.setName("Only one");
        this.conversations.saveCollection(collection);
        this.conversations.addToCollection(collection.getId(), first.getId());
        Assertions.assertEquals(
            this.ids(this.conversations.collectionConversations(collection.getId(), 10, 0)),
            this.ids(this.search(10, 0, "", null, null, collection.getId())));
    }

    @Test
    public void oneCharacterQueryKeepsTitleSubstringMatching() {
        Conversation titleMatch = this.conversation("Alpha", 2000L, false, false);
        Conversation messageOnly = this.conversation("Zulu", 1000L, false, false);
        this.message(messageOnly, "banana", 1000L);

        List<Conversation> hits = this.search(10, 0, "a", null, null, null);
        Assertions.assertTrue(this.contains(hits, titleMatch.getId()));
        Assertions.assertFalse(this.contains(hits, messageOnly.getId()));
    }

    @Test
    public void queryLongerThanFourHundredCharactersIsBounded() {
        StringBuilder longQuery = new StringBuilder();
        for (int index = 0; index < 80; index++) {
            longQuery.append("term ");
        }
        // This term starts past the 400-character bound and must be ignored.
        longQuery.append("beyond");

        Conversation titleMatch = this.conversation("term report", 2000L, false, false);
        Conversation messageOnly = this.conversation("plain", 1000L, false, false);
        this.message(messageOnly, "beyond", 1000L);

        List<Conversation> hits = this.search(10, 0, longQuery.toString(), null, null, null);
        Assertions.assertTrue(this.contains(hits, titleMatch.getId()));
        Assertions.assertFalse(this.contains(hits, messageOnly.getId()));
    }

    private List<Conversation> search(int limit, int offset, String query, Boolean pinned,
                                      Boolean archived, UUID collectionId) {
        return this.conversations.searchConversations(limit, offset, query, pinned, archived,
            collectionId);
    }

    private Conversation conversation(String title, long updatedAt, boolean pinned,
                                      boolean archived) {
        Conversation conversation = new Conversation();
        conversation.setTitle(title);
        conversation.setUpdatedAt(updatedAt);
        conversation.setPinned(pinned);
        conversation.setArchived(archived);
        this.conversations.save(conversation);
        return conversation;
    }

    private void message(Conversation conversation, String text, long createdAt) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversation.getId());
        message.setText(text);
        message.setContentJson("{\"text\":\"" + text + "\"}");
        message.setCreatedAt(createdAt);
        this.conversations.appendMessage(message);
    }

    private void addIds(Set<UUID> target, List<Conversation> page) {
        for (int index = 0; index < page.size(); index++) {
            target.add(page.get(index).getId());
        }
    }

    private List<UUID> ids(List<Conversation> page) {
        ArrayList<UUID> ids = new ArrayList<UUID>();
        for (int index = 0; index < page.size(); index++) {
            ids.add(page.get(index).getId());
        }
        return ids;
    }

    private boolean contains(List<Conversation> page, UUID id) {
        for (int index = 0; index < page.size(); index++) {
            if (page.get(index).getId().equals(id)) {
                return true;
            }
        }
        return false;
    }
}
