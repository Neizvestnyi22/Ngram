/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.debug;

import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashMap;

/** Channels that the app creates by itself during a test: they live until the app is closed. */
final class DemoVault {
    private static final long FIRST = 990_000_001L;
    private static final HashMap<Long, TLRPC.TL_channel> channels = new HashMap<>();
    private static final HashMap<Long, ArrayList<TLRPC.Message>> messages = new HashMap<>();
    private static int lastId = 1;

    private DemoVault() {
    }

    /** Null when the request is not about such a channel. */
    static synchronized TLObject answer(TLObject request) {
        if (request instanceof TLRPC.TL_channels_createChannel) {
            final TLRPC.TL_channel chat = new TLRPC.TL_channel();
            chat.id = FIRST + channels.size();
            chat.access_hash = 7;
            chat.title = ((TLRPC.TL_channels_createChannel) request).title;
            chat.broadcast = true;
            chat.creator = true;
            chat.admin_rights = new TLRPC.TL_chatAdminRights();
            chat.admin_rights.post_messages = true;
            chat.photo = new TLRPC.TL_chatPhotoEmpty();
            chat.date = Demo.now();
            chat.participants_count = 1;
            chat.flags = 8192 | 131072 | 16384;
            channels.put(chat.id, chat);
            messages.put(chat.id, new ArrayList<>());
            return updates(chat);
        } else if (request instanceof TLRPC.TL_channels_updateUsername) {
            final TLRPC.TL_channels_updateUsername req = (TLRPC.TL_channels_updateUsername) request;
            final TLRPC.TL_channel chat = channels.get(req.channel.channel_id);
            if (chat != null) {
                chat.username = req.username;
                chat.flags |= 64;
                return new TLRPC.TL_boolTrue();
            }
        } else if (request instanceof TLRPC.TL_contacts_resolveUsername) {
            for (TLRPC.TL_channel chat : channels.values()) {
                if (((TLRPC.TL_contacts_resolveUsername) request).username.equalsIgnoreCase(chat.username)) {
                    final TLRPC.TL_contacts_resolvedPeer found = new TLRPC.TL_contacts_resolvedPeer();
                    found.peer = new TLRPC.TL_peerChannel();
                    found.peer.channel_id = chat.id;
                    found.chats.add(chat);
                    return found;
                }
            }
        } else if (request instanceof TLRPC.TL_messages_getHistory) {
            final TLRPC.TL_messages_getHistory req = (TLRPC.TL_messages_getHistory) request;
            final ArrayList<TLRPC.Message> all = messages.get(req.peer.channel_id);
            if (all != null) {
                final TLRPC.TL_messages_channelMessages res = new TLRPC.TL_messages_channelMessages();
                for (int i = all.size() - 1; i >= 0 && res.messages.size() < Math.max(1, req.limit); i--) {
                    if (req.offset_id == 0 || all.get(i).id < req.offset_id) {
                        res.messages.add(all.get(i));
                    }
                }
                res.count = all.size();
                res.pts = 1;
                res.chats.add(channels.get(req.peer.channel_id));
                return res;
            }
        } else if (request instanceof TLRPC.TL_messages_sendMessage) {
            final TLRPC.TL_messages_sendMessage req = (TLRPC.TL_messages_sendMessage) request;
            final ArrayList<TLRPC.Message> all = messages.get(req.peer.channel_id);
            if (all != null) {
                final TLRPC.TL_message message = new TLRPC.TL_message();
                message.id = ++lastId;
                message.message = req.message;
                message.date = Demo.now();
                message.post = true;
                message.out = true;
                message.peer_id = new TLRPC.TL_peerChannel();
                message.peer_id.channel_id = req.peer.channel_id;
                message.from_id = message.peer_id;
                message.dialog_id = -req.peer.channel_id;
                message.media = new TLRPC.TL_messageMediaEmpty();
                message.entities = req.entities == null ? new ArrayList<>() : req.entities;
                message.flags = 128;
                all.add(message);
                final TLRPC.TL_updates sent = updates(channels.get(req.peer.channel_id));
                final org.telegram.tgnet.tl.TL_update.TL_updateMessageID number = new org.telegram.tgnet.tl.TL_update.TL_updateMessageID();
                number.id = message.id;
                number.random_id = req.random_id;
                sent.updates.add(number);
                return sent;
            }
        } else if (request instanceof TLRPC.TL_messages_editMessage) {
            final TLRPC.TL_messages_editMessage req = (TLRPC.TL_messages_editMessage) request;
            final ArrayList<TLRPC.Message> all = messages.get(req.peer.channel_id);
            if (all != null) {
                for (TLRPC.Message message : all) {
                    if (message.id == req.id) {
                        message.message = req.message;
                        message.entities = req.entities == null ? new ArrayList<>() : req.entities;
                        return updates(channels.get(req.peer.channel_id));
                    }
                }
            }
        } else if (request instanceof TLRPC.TL_messages_updatePinnedMessage) {
            final TLRPC.TL_channel chat = channels.get(((TLRPC.TL_messages_updatePinnedMessage) request).peer.channel_id);
            if (chat != null) {
                return updates(chat);
            }
        } else if (request instanceof TLRPC.TL_channels_deleteMessages) {
            final TLRPC.TL_channels_deleteMessages req = (TLRPC.TL_channels_deleteMessages) request;
            final ArrayList<TLRPC.Message> all = messages.get(req.channel.channel_id);
            if (all != null) {
                all.removeIf(message -> req.id.contains(message.id));
                return new TLRPC.TL_messages_affectedMessages();
            }
        }
        return null;
    }

    private static TLRPC.TL_updates updates(TLRPC.Chat chat) {
        final TLRPC.TL_updates updates = new TLRPC.TL_updates();
        updates.chats.add(chat);
        updates.date = Demo.now();
        return updates;
    }
}
