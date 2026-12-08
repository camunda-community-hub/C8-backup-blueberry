package io.camunda.blueberry.scheduler;

import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The messages of the schedulers (what a scheduler did, and why it did nothing), kept for some hours, for each scheduler.
 * Used from the scheduler threads and from the REST thread: every access is synchronized.
 */
@Component
public class SchedulerMessage {

    /**
     * How long a message is kept
     */
    public static final int KEEP_HOURS = 24;

    /**
     * The most messages kept for one scheduler (the oldest are removed): the backup scheduler writes one message each minute
     */
    public static final int MAX_MESSAGES = 300;

    private final Map<String, List<SavedMessage>> messages = new HashMap<>();

    /**
     * Add a message
     *
     * @return the message saved, to complete it later (appendToMessage)
     */
    public synchronized SavedMessage addMessage(String component, String message) {
        purgeMessage();
        SavedMessage savedMessage = new SavedMessage();
        savedMessage.message = message;
        savedMessage.timestampUTC = LocalDateTime.now(ZoneOffset.UTC);
        messages.computeIfAbsent(component, k -> new ArrayList<>()).add(savedMessage);
        return savedMessage;
    }

    /**
     * Complete a message already saved (for example with the end of the operation it announced)
     */
    public synchronized void appendToMessage(SavedMessage savedMessage, String text) {
        savedMessage.message = savedMessage.message + text;
    }

    /**
     * The messages of the component, the newest first. Never null
     */
    public synchronized List<SavedMessage> getMessages(String component) {
        purgeMessage();
        List<SavedMessage> list = new ArrayList<>(messages.getOrDefault(component, List.of()));
        java.util.Collections.reverse(list);
        return list;
    }

    private void purgeMessage() {
        LocalDateTime limit = LocalDateTime.now(ZoneOffset.UTC).minusHours(KEEP_HOURS);
        for (List<SavedMessage> list : messages.values()) {
            list.removeIf(savedMessage -> savedMessage.timestampUTC.isBefore(limit));
            while (list.size() > MAX_MESSAGES) {
                list.remove(0);
            }
        }
    }

    /**
     * A message, with its time (UTC)
     */
    public static class SavedMessage {
        public String message;
        public LocalDateTime timestampUTC;
    }
}
