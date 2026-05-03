package io.mrarm.chatlib.irc.filters;

import io.mrarm.chatlib.ResponseCallback;
import io.mrarm.chatlib.dto.*;
import io.mrarm.chatlib.irc.MessageFilter;
import io.mrarm.chatlib.irc.ServerConnectionData;
import io.mrarm.chatlib.irc.cap.BatchCapability;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ZNCPlaybackMessageFilter implements MessageFilter, BatchCapability.BatchListener {

    private static final String ZNC_PLAYBACK_BATCH = "znc.in/playback";

    private final static MessageFilterOptions messagesOnlyFilter;
    private final Map<String, List<MessageInfo>> channelData = new HashMap<>();
    private boolean passthru = false;

    public ZNCPlaybackMessageFilter(ServerConnectionData connectionData) {
        connectionData.getCapabilityManager().getCapability(BatchCapability.class).addBatchListener(ZNC_PLAYBACK_BATCH, this);
    }

    @Override
    public boolean filter(ServerConnectionData connection, String channel, MessageInfo messageInfo) {
        if (!passthru && messageInfo.getBatch() != null && messageInfo.getBatch().getType().equals(ZNC_PLAYBACK_BATCH)) {
            // Store the message for processing it later
            if (!channelData.containsKey(channel))
                channelData.put(channel, new ArrayList<>());
            channelData.get(channel).add(messageInfo);
            return false;
        }
        return true;
    }

    @Override
    public void onBatchStart(ServerConnectionData connection, BatchInfo batch) {
        // stub
    }

    @Override
    public void onBatchEnd(final ServerConnectionData connection, BatchInfo batch) {
        passthru = true;
        for (final Map.Entry<String, List<MessageInfo>> entry : channelData.entrySet()) {
            final String channel = entry.getKey();
            final List<MessageInfo> batchMessages = entry.getValue();
            connection.getMessageStorageApi().getMessages(channel, batchMessages.size(), messagesOnlyFilter, null,
                    new ResponseCallback<MessageList>() {
                        @Override
                        public void onResponse(MessageList messageList) {
                            processPlaybackBatch(connection, channel, batchMessages,
                                    messageList != null ? messageList.getMessages() : null);
                        }
                    }, null);
        }
        passthru = false;
        channelData.clear();
    }

    private void processPlaybackBatch(ServerConnectionData connection, String channel,
                                      List<MessageInfo> batchMessages, List<MessageInfo> currentMessages) {
        int overlap;
        int currentSize = currentMessages != null ? currentMessages.size() : 0;
        for (overlap = Math.min(batchMessages.size(), currentSize); overlap >= 1; overlap--) {
            boolean matched = true;
            for (int j = 0; j < overlap; j++) {
                MessageInfo l = batchMessages.get(j);
                MessageInfo r = currentMessages.get(currentMessages.size() - overlap + j);
                if (!l.getMessage().equals(r.getMessage()) ||
                        !l.getSender().getNick().equals(r.getSender().getNick())) {
                    matched = false;
                    break;
                }
            }
            if (matched)
                break;
        }
        for (int i = overlap; i < batchMessages.size(); i++) {
            MessageInfo message = batchMessages.get(i);
            if (!connection.getMessageFilterList().filterMessage(connection, channel, message))
                return;
            connection.getMessageStorageApi().addMessage(channel, message, null, null);
        }
    }

    static {
        messagesOnlyFilter = new MessageFilterOptions();
        messagesOnlyFilter.restrictToMessageTypes = new ArrayList<>();
        messagesOnlyFilter.restrictToMessageTypes.add(MessageInfo.MessageType.NORMAL);
        messagesOnlyFilter.restrictToMessageTypes.add(MessageInfo.MessageType.ME);
    }

}
