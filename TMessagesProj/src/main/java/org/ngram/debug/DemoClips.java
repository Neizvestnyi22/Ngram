package org.ngram.debug;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.view.Surface;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayList;

/** Invented clips with comments for the demo account. The videos are drawn on the device. */
final class DemoClips {

    private static final int FIRST = 500;       // ids of the posts in every channel
    private static final int POSTS = 12;
    static final long CHAT = 5554001L;          // where the comments are
    private static final long WAVES = 5553101L, CITY = 5553102L;    // channels the user has not joined
    private static final int[][] SIZES = {{720, 1280, 9}, {1280, 720, 7}, {720, 900, 6}};
    private static final String[] TEXTS = {
        "**Утро в горах**\nСнято на рассвете, без фильтров. Полный маршрут — https://example.com/route, вопросы — @alice_v. #горы #рассвет\n\nДорога заняла четыре часа, но вид того стоил: туман лежал в долине до девяти утра, а потом солнце подняло его за десять минут.",
        "Как мы делаем кадры: `ISO 100, 1/250`",
        "",
        "Коротко о главном за день 🔥",
    };

    private static final String[] SPEECH = {"food.wav", "animals.wav", "sport.wav", "chat.wav", "music.wav", "late.wav"};

    private DemoClips() {
    }

    static void prepare() {
        for (int number = 0; number < SIZES.length; number++) {
            final TLRPC.Document document = video(number);
            for (boolean cache : new boolean[]{true, false}) {
                final File file = FileLoader.getInstance(UserConfig.selectedAccount).getPathToAttach(document, cache);
                if (file == null || file.length() > 0) {
                    continue;
                }
                try {
                    draw(new File(file.getPath() + ".part"), number);
                    new File(file.getPath() + ".part").renameTo(file);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
    }

    private static void draw(File file, int number) throws Exception {
        draw(file, number, SIZES[number][0], SIZES[number][1], SIZES[number][2]);
    }

    static void draw(File file, int number, int w, int h, int seconds) throws Exception {
        final int frames = seconds * 15;
        final MediaFormat format = MediaFormat.createVideoFormat("video/avc", w, h);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        format.setInteger(MediaFormat.KEY_BIT_RATE, 1200000);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, 15);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        final MediaCodec codec = MediaCodec.createEncoderByType("video/avc");
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        final Surface surface = codec.createInputSurface();
        codec.start();
        final MediaMuxer muxer = new MediaMuxer(file.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final int[][] skies = {{0xFF3B2A6B, 0xFFE07BB0}, {0xFF0E3A5B, 0xFF7CE0C3}, {0xFF5B2A0E, 0xFFFFC36E}};
        int track = -1, written = 0;
        for (int frame = 0; frame <= frames; frame++) {
            if (frame < frames) {
                final Canvas canvas = surface.lockHardwareCanvas();
                paint.setShader(new LinearGradient(0, 0, 0, h, skies[number][0], skies[number][1], Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, w, h, paint);
                paint.setShader(null);
                paint.setColor(0xFFFFF3C4);
                canvas.drawCircle(w * (.15f + .7f * frame / frames), h * (.45f - .15f * (float) Math.sin(Math.PI * frame / frames)), 70, paint);
                paint.setColor(0xFFFFFFFF);
                paint.setTextSize(64);
                canvas.drawText("Видео " + (number + 1) + "  " + String.format(java.util.Locale.US, "%.1f", frame / 15f), 60, h * .6f, paint);
                surface.unlockCanvasAndPost(canvas);
            } else {
                codec.signalEndOfInputStream();
            }
            while (true) {
                final int index = codec.dequeueOutputBuffer(info, frame < frames ? 20000 : 500000);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                } else if (index >= 0) {
                    final ByteBuffer data = codec.getOutputBuffer(index);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                        info.presentationTimeUs = written++ * 1000000L / 15;
                        muxer.writeSampleData(track, data, info);
                    }
                    codec.releaseOutputBuffer(index, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break;
                    }
                } else if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    break;
                }
            }
        }
        codec.stop();
        codec.release();
        surface.release();
        muxer.stop();
        muxer.release();
    }

    private static TLRPC.Document video(int number) {
        final TLRPC.TL_document document = new TLRPC.TL_document();
        document.id = 890000 + number;
        document.access_hash = 1;
        document.file_reference = new byte[0];
        document.dc_id = 2;
        document.mime_type = "video/mp4";
        document.date = Demo.now() - 3600;
        final TLRPC.TL_documentAttributeVideo attribute = new TLRPC.TL_documentAttributeVideo();
        attribute.supports_streaming = true;
        attribute.w = SIZES[number][0];
        attribute.h = SIZES[number][1];
        attribute.duration = SIZES[number][2];
        document.attributes.add(attribute);
        final TLRPC.TL_documentAttributeFilename name = new TLRPC.TL_documentAttributeFilename();
        name.file_name = "clip.mp4";
        document.attributes.add(name);
        // the loader deletes a file whose length is not the announced one
        document.size = Math.max(1, FileLoader.getInstance(UserConfig.selectedAccount).getPathToAttach(document, true).length());
        return document;
    }

    static TLRPC.MessageMedia media(int number, long channel, int i) {
        final TLRPC.TL_messageMediaDocument media = new TLRPC.TL_messageMediaDocument();
        media.flags |= 1;
        media.video = true;
        media.document = video(number);
        // every post has a file of its own, as in life: the feed shows the same file once
        final File drawn = FileLoader.getInstance(UserConfig.selectedAccount).getPathToAttach(media.document, true);
        media.document.id += 1000L * ((channel % 1000) * 100 + i + 1);
        for (boolean cache : new boolean[]{true, false}) {
            final File own = FileLoader.getInstance(UserConfig.selectedAccount).getPathToAttach(media.document, cache);
            if (own != null && own.length() == 0 && drawn.length() > 0) {
                try {
                    AndroidUtilities.copyFile(drawn, own);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
        return media;
    }

    /** Public channels that only a search by a tag finds, one for each tag of each topic. */
    private static final long PUBLIC = 5553200L;
    private static final int[] AGES = {0, 5, 30, 90, 300, 700}, VIEWS = {400, 2500, 9000, 21000, 64000, 910000};
    private static ArrayList<String> tags;

    private static ArrayList<String> tags() {
        if (tags == null) {
            final ArrayList<String> all = new ArrayList<>();
            for (org.ngram.clips.ClipsTopic topic : org.ngram.clips.ClipsTopic.values()) {
                all.addAll(topic.getTags());
            }
            tags = all;
        }
        return tags;
    }

    private static boolean isPublic(long channel) {
        return channel >= PUBLIC && channel < PUBLIC + tags().size();
    }

    static ArrayList<TLRPC.Chat> channels() {
        final ArrayList<TLRPC.Chat> list = new ArrayList<>();
        list.add(Demo.channel(WAVES, "Шум волн", "sound_of_waves"));
        final TLRPC.Chat city = Demo.channel(CITY, "Город ночью", "night_city_demo");
        city.verified = true;
        list.add(city);
        for (int i = 0; i < tags().size(); i++) {
            list.add(Demo.channel(PUBLIC + i, "Канал про " + tags().get(i), "public_demo_" + i));
        }
        for (TLRPC.Chat chat : list) {
            chat.left = true;
            chat.participants_count = 48200;
        }
        final TLRPC.TL_channel chat = new TLRPC.TL_channel();
        chat.id = CHAT;
        chat.access_hash = CHAT * 17;
        chat.megagroup = true;
        chat.flags = 8192;
        chat.title = "Обсуждение";
        chat.photo = new TLRPC.TL_chatPhotoEmpty();
        chat.date = Demo.now() - 86400 * 90;
        chat.default_banned_rights = new TLRPC.TL_chatBannedRights();
        chat.left = true;
        list.add(chat);
        return list;
    }

    private static TLRPC.TL_message post(long channel, int id) {
        final int i = id - FIRST;
        final TLRPC.TL_message m = new TLRPC.TL_message();
        m.id = id;
        final TLRPC.TL_peerChannel peer = new TLRPC.TL_peerChannel();
        peer.channel_id = channel;
        m.peer_id = peer;
        m.dialog_id = -channel;
        m.post = true;
        m.date = Demo.now() - (POSTS - i) * 4100 - (int) (channel % 7) * 900;
        m.views = 15300 + i * 870;
        m.forwards = 120 + i * 9;
        if (isPublic(channel)) {
            final int n = (int) (channel - PUBLIC), views = VIEWS[(n * 7 + n / 6) % VIEWS.length];
            m.date = Demo.now() - AGES[n * 5 % AGES.length] * 3600 - (POSTS - i) * 1300;
            m.views = views + i * views / 50;
            m.forwards = views / 60;
        }
        m.flags |= 1024 | 512;
        // posts 3, 4 and 5 are one album: video, photo, video
        final boolean album = i >= 3 && i <= 5 && !isPublic(channel) && channel != WAVES && channel != CITY;
        m.media = channel == WAVES ? Demo.picture(20 + i) : i == 4 && channel != CITY ? Demo.picture(2) : media(i % SIZES.length, channel, i);
        if (channel == CITY && given(SPEECH[i % SPEECH.length]).exists()) {
            place(m.media.document, given(SPEECH[i % SPEECH.length]));
        }
        if (album) {
            m.grouped_id = channel * 100 + 1;
            m.flags |= 131072;
        }
        m.message = "";
        if (isPublic(channel) && i == 1 || channel == WAVES || channel == CITY) {
            m.message = "";     // no words: the topic is told by the other posts of the channel or by the picture
        } else if (isPublic(channel) && i == 2) {
            format(m, "Заработок от 500$ в день! Казино дарит промокод, выплаты сразу #" + tags().get((int) (channel - PUBLIC)));
        } else if (isPublic(channel) && i == 3) {
            format(m, "Матч дня: вратарь отбил пенальти, команда вышла в финал лиги #" + tags().get((int) (channel - PUBLIC)));
        } else if (!album || i == 3) {
            format(m, album ? "Альбом: два видео и фото, листайте вбок" : isPublic(channel) ? "Пост о том, чем живёт канал #" + tags().get((int) (channel - PUBLIC)) : TEXTS[i % TEXTS.length]);
        }
        final TLRPC.TL_messageReactions reactions = new TLRPC.TL_messageReactions();
        final String[] emoji = {"\u2764", "\uD83D\uDD25", "\uD83D\uDC4D"};
        for (int k = 0; k < emoji.length; k++) {
            final TLRPC.TL_reactionCount count = new TLRPC.TL_reactionCount();
            final TLRPC.TL_reactionEmoji reaction = new TLRPC.TL_reactionEmoji();
            reaction.emoticon = emoji[k];
            count.reaction = reaction;
            count.count = 340 / (k + 1) + i;
            reactions.results.add(count);
        }
        m.reactions = reactions;
        m.flags |= 1048576;
        final TLRPC.TL_messageReplies replies = new TLRPC.TL_messageReplies();
        replies.comments = i % 4 != 2;
        if (replies.comments) {
            replies.flags |= 1;
            replies.channel_id = CHAT;
            replies.replies = 14;
            m.replies = replies;
            m.flags |= 8388608;
        }
        return m;
    }

    /** Bold, code, links, mentions and tags, as the server marks them. */
    static void format(TLRPC.Message m, String text) {
        final java.util.regex.Matcher marks = java.util.regex.Pattern.compile("\\*\\*(.+?)\\*\\*|`(.+?)`").matcher(text);
        final StringBuilder out = new StringBuilder();
        int from = 0;
        while (marks.find()) {
            out.append(text, from, marks.start());
            final boolean bold = marks.group(1) != null;
            final TLRPC.MessageEntity entity = bold ? new TLRPC.TL_messageEntityBold() : new TLRPC.TL_messageEntityCode();
            entity.offset = out.length();
            out.append(bold ? marks.group(1) : marks.group(2));
            entity.length = out.length() - entity.offset;
            m.entities.add(entity);
            from = marks.end();
        }
        m.message = out.append(text.substring(from)).toString();
        final java.util.regex.Matcher links = java.util.regex.Pattern.compile("(https://[^\\s,]+)|(@\\w+)|(#[а-яa-z]+)").matcher(m.message);
        while (links.find()) {
            final TLRPC.MessageEntity entity = links.group(1) != null ? new TLRPC.TL_messageEntityUrl() : links.group(2) != null ? new TLRPC.TL_messageEntityMention() : new TLRPC.TL_messageEntityHashtag();
            entity.offset = links.start();
            entity.length = links.end() - links.start();
            m.entities.add(entity);
        }
        if (!m.entities.isEmpty()) {
            m.flags |= 128;
        }
    }

    private static TLRPC.TL_message comment(int id, long from, String text, int minutes, int answerTo) {
        final TLRPC.TL_message m = new TLRPC.TL_message();
        m.id = id;
        final TLRPC.TL_peerChannel peer = new TLRPC.TL_peerChannel();
        peer.channel_id = CHAT;
        m.peer_id = peer;
        m.dialog_id = -CHAT;
        final TLRPC.TL_peerUser author = new TLRPC.TL_peerUser();
        author.user_id = from;
        m.from_id = author;
        m.flags |= 256 | 8;
        m.date = Demo.now() - minutes * 60;
        format(m, text);
        final TLRPC.TL_messageReplyHeader header = new TLRPC.TL_messageReplyHeader();
        header.flags |= 16;
        header.reply_to_msg_id = answerTo;
        if (answerTo != 100) {
            header.flags |= 2;
            header.reply_to_top_id = 100;
        }
        m.reply_to = header;
        if (id % 3 == 0) {
            final TLRPC.TL_messageReactions reactions = new TLRPC.TL_messageReactions();
            final TLRPC.TL_reactionCount count = new TLRPC.TL_reactionCount();
            final TLRPC.TL_reactionEmoji reaction = new TLRPC.TL_reactionEmoji();
            reaction.emoticon = "\u2764";
            count.reaction = reaction;
            count.count = 5 + id % 40;
            reactions.results.add(count);
            m.reactions = reactions;
            m.flags |= 1048576;
        }
        return m;
    }

    private static TLRPC.TL_messages_channelMessages list(ArrayList<TLRPC.Message> messages, int count) {
        final TLRPC.TL_messages_channelMessages list = new TLRPC.TL_messages_channelMessages();
        list.messages.addAll(messages);
        list.count = count;
        list.users.addAll(Demo.people());
        list.chats.addAll(Demo.groups());
        list.chats.addAll(channels());
        return list;
    }

    private static ArrayList<TLRPC.Message> posts(long channel, int before) {
        final ArrayList<TLRPC.Message> list = new ArrayList<>();
        final int count = isPublic(channel) ? 8 : POSTS;
        for (int id = FIRST + count - 1; id >= FIRST; id--) {
            if ((before == 0 || id < before) && id != FIRST + 4) {    // the photo of the album is not a video
                list.add(post(channel, id));
            }
        }
        return list;
    }

    /** Files put there by hand: speech models and recordings of speech, to check the topic told by the speech. */
    private static File given(String name) {
        return new File(org.telegram.messenger.ApplicationLoader.applicationContext.getExternalFilesDir("asr"), name);
    }

    static void place(TLRPC.Document document, File from) {
        document.size = from.length();
        for (boolean cache : new boolean[]{true, false}) {
            final File to = FileLoader.getInstance(UserConfig.selectedAccount).getPathToAttach(document, cache);
            if (to != null && to.length() != from.length()) {
                try {
                    AndroidUtilities.copyFile(from, to);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
    }

    /** A story in which somebody speaks. */
    static void story() {
        final File sound = given(SPEECH[0]);
        final org.telegram.ui.ActionBar.BaseFragment last = org.telegram.ui.LaunchActivity.getSafeLastFragment();
        if (last == null || !sound.exists()) {
            android.util.Log.i("ngram.check", "no speech for the story");
            return;
        }
        final org.telegram.tgnet.tl.TL_stories.TL_storyItem story = new org.telegram.tgnet.tl.TL_stories.TL_storyItem();
        story.id = 7;
        story.dialogId = Demo.ALICE;
        story.date = Demo.now() - 600;
        story.expire_date = Demo.now() + 80000;
        story.isPublic = true;
        story.caption = "What we talked about today, in a few words";
        story.media = media(1, 9, 9);
        story.media.document.id += 500;
        place(story.media.document, sound);
        // the player of the stories looks in their own directory
        final File own = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_STORIES), FileLoader.getAttachFileName(story.media.document));
        try {
            if (own.length() != sound.length()) AndroidUtilities.copyFile(sound, own);
        } catch (Exception e) {
            FileLog.e(e);
        }
        last.getOrCreateStoryViewer().open(last.getParentActivity(), story, null);
    }

    private static org.telegram.tgnet.Vector<TLRPC.TL_transcriptionModel> models() {
        final org.telegram.tgnet.Vector<TLRPC.TL_transcriptionModel> list = new org.telegram.tgnet.Vector<>(TLRPC.TL_transcriptionModel::TLdeserialize);
        final String[][] all = {{"en-ru-uk.tzf.gz", "en", "ru", "uk"}, {"tinylid.bin.gz", "tinylid"}, {"silero_vad.onnx.gz", "silero-vad"}};
        for (int i = 0; i < all.length; i++) {
            final File file = given(all[i][0]);
            if (!file.exists()) {
                continue;
            }
            final TLRPC.TL_transcriptionModel model = new TLRPC.TL_transcriptionModel();
            final TLRPC.TL_document document = new TLRPC.TL_document();
            document.id = 895000 + i;
            document.access_hash = 1;
            document.file_reference = new byte[0];
            document.dc_id = 2;
            document.mime_type = "application/gzip";
            final TLRPC.TL_documentAttributeFilename name = new TLRPC.TL_documentAttributeFilename();
            name.file_name = all[i][0];
            document.attributes.add(name);
            place(document, file);
            model.document = document;
            model.languages.addAll(java.util.Arrays.asList(all[i]).subList(1, all[i].length));
            model.version = 1;
            list.objects.add(model);
        }
        return list;
    }

    /** Null when the request is not about the clips. */
    static TLObject answer(TLObject request) {
        if (request instanceof TLRPC.TL_messages_getTranscriptionModels) {
            return models();
        } else if (request instanceof TLRPC.TL_channels_getChannelRecommendations) {
            final TLRPC.TL_messages_chats chats = new TLRPC.TL_messages_chats();
            final TLRPC.InputChannel like = ((TLRPC.TL_channels_getChannelRecommendations) request).channel;
            if (like != null && isPublic(like.channel_id)) {
                // the other channels of the same topic
                final int first = (int) (like.channel_id - PUBLIC) / 3 * 3;
                chats.chats.addAll(channels().subList(2 + first, 5 + first));
            } else {
                chats.chats.addAll(channels().subList(0, 2));
            }
            return chats;
        } else if (request instanceof TLRPC.TL_channels_searchPosts) {
            final TLRPC.TL_channels_searchPosts search = (TLRPC.TL_channels_searchPosts) request;
            final int which = tags().indexOf(search.hashtag);
            return list(search.offset_id == 0 && which >= 0 ? posts(PUBLIC + which, 0) : new ArrayList<>(), POSTS);
        } else if (request instanceof TLRPC.TL_contacts_search && ((TLRPC.TL_contacts_search) request).broadcasts) {
            final TLRPC.TL_contacts_found found = new TLRPC.TL_contacts_found();
            final String asked = ((TLRPC.TL_contacts_search) request).q.toLowerCase(java.util.Locale.ROOT);
            for (TLRPC.Chat chat : channels()) {
                if (chat.id != CHAT && chat.title.toLowerCase(java.util.Locale.ROOT).contains(asked)) {
                    final TLRPC.TL_peerChannel peer = new TLRPC.TL_peerChannel();
                    peer.channel_id = chat.id;
                    found.results.add(peer);
                    found.chats.add(chat);
                }
            }
            return found;
        } else if (request instanceof TLRPC.TL_contacts_resolveUsername) {
            // the names of the real open list stand for the made-up channels here
            final String name = ((TLRPC.TL_contacts_resolveUsername) request).username;
            final java.util.List<String> known = java.util.Arrays.asList("durov", "telegram", "telegramtips");
            final int which = known.indexOf(name.toLowerCase(java.util.Locale.ROOT));
            for (TLRPC.Chat chat : channels()) {
                if (which >= 0 ? chat.id == PUBLIC + which : name.equalsIgnoreCase(chat.username)) {
                    final TLRPC.TL_contacts_resolvedPeer found = new TLRPC.TL_contacts_resolvedPeer();
                    found.peer = new TLRPC.TL_peerChannel();
                    found.peer.channel_id = chat.id;
                    found.chats.add(chat);
                    return found;
                }
            }
            return null;
        } else if (request instanceof TLRPC.TL_messages_searchGlobal) {
            final TLRPC.TL_messages_searchGlobal search = (TLRPC.TL_messages_searchGlobal) request;
            if (!search.broadcasts_only) {
                return null;
            }
            return list(search.offset_id == 0 ? posts(Demo.SPACE, 0) : new ArrayList<>(), POSTS);
        } else if (request instanceof TLRPC.TL_messages_search) {
            final TLRPC.TL_messages_search search = (TLRPC.TL_messages_search) request;
            final long channel = search.peer == null ? 0 : search.peer.channel_id;
            return list(channel == WAVES || channel == CITY || isPublic(channel) ? posts(channel, search.offset_id) : new ArrayList<>(), POSTS);
        } else if (request instanceof TLRPC.TL_channels_getMessages) {
            final TLRPC.TL_channels_getMessages get = (TLRPC.TL_channels_getMessages) request;
            final ArrayList<TLRPC.Message> found = new ArrayList<>();
            for (Integer id : get.id) {
                if (id >= FIRST && id < FIRST + POSTS) {
                    found.add(post(get.channel.channel_id, id));
                }
            }
            return list(found, found.size());
        } else if (request instanceof TLRPC.TL_messages_getDiscussionMessage) {
            final TLRPC.TL_messages_getDiscussionMessage get = (TLRPC.TL_messages_getDiscussionMessage) request;
            final TLRPC.TL_messages_discussionMessage found = new TLRPC.TL_messages_discussionMessage();
            final TLRPC.TL_message root = comment(100, Demo.EVA, "", 600, 100);
            root.reply_to = null;
            root.flags &= ~8;
            root.message = post(get.peer.channel_id, get.msg_id).message;
            found.messages.add(root);
            found.max_id = 113;
            found.flags |= 1;
            found.users.addAll(Demo.people());
            found.chats.addAll(Demo.groups());
            found.chats.addAll(channels());
            return found;
        } else if (request instanceof TLRPC.TL_messages_getReplies) {
            final TLRPC.TL_messages_getReplies get = (TLRPC.TL_messages_getReplies) request;
            final long[] who = {Demo.ALICE, Demo.MARK, Demo.EVA, Demo.SASHA};
            final String[] what = {"Невероятно красиво!", "А где это снято? Хочу туда летом", "**Лучшее**, что я видел за неделю 🔥", "Подробнее про маршрут: https://example.com/route",
                "Очень длинный комментарий, чтобы проверить перенос строк: погода в горах меняется быстро, поэтому берите дождевик, запас воды и тёплую кофту даже в июле."};
            final ArrayList<TLRPC.Message> all = new ArrayList<>();
            for (int i = 13; i >= 0; i--) {
                all.add(comment(101 + i, who[i % who.length], what[i % what.length], 5 + (13 - i) * 37, i % 5 == 4 ? 100 + i : 100));
            }
            final ArrayList<TLRPC.Message> page = new ArrayList<>();
            for (TLRPC.Message m : all) {
                if (get.add_offset < 0 ? m.id >= get.offset_id : get.offset_id == 0 || m.id < get.offset_id) {
                    page.add(m);
                }
            }
            return list(page, 14);
        } else if (request instanceof TLRPC.TL_channels_getFullChannel) {
            final TLRPC.TL_messages_chatFull full = new TLRPC.TL_messages_chatFull();
            final TLRPC.TL_channelFull info = new TLRPC.TL_channelFull();
            info.id = ((TLRPC.TL_channels_getFullChannel) request).channel.channel_id;
            info.about = "";
            info.chat_photo = new TLRPC.TL_photoEmpty();
            info.notify_settings = new TLRPC.TL_peerNotifySettings();
            info.available_reactions = new TLRPC.TL_chatReactionsAll();
            info.participants_count = 48200;
            full.full_chat = info;
            full.chats.addAll(Demo.groups());
            full.chats.addAll(channels());
            return full;
        } else if (request instanceof TLRPC.TL_messages_sendReaction) {
            final TLRPC.TL_updates updates = new TLRPC.TL_updates();
            updates.date = Demo.now();
            return updates;
        }
        return null;
    }
}
