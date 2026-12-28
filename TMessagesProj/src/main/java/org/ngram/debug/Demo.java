package org.ngram.debug;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Process;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LiteMode;

import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;

/**
 * A made-up account for looking at the app's screens without signing in. Debug builds only:
 *
 *   adb shell am start -n org.ngram.messenger/org.ngram.icon.DefaultIcon --ez demo true
 *
 * The first start only switches the demo on and closes the app; start it once more.
 *
 * It signs nobody in. The account exists only on the device, and while it is active nothing
 * that needs an account is sent to Telegram: the few requests that fill the main screens are
 * answered here with invented chats, the rest are dropped. Clear the app's data to leave it.
 */
public final class Demo {

    static final long ME = 5550001L;
    static final long ALICE = 5551001L, MARK = 5551002L, EVA = 5551003L, SASHA = 5551004L;
    static final long TEAM = 5552001L;      // a basic group
    static final long NEWS = 5553001L;      // a channel
    static final long SPACE = 5553002L, CODE = 5553003L, DESIGN = 5553004L;   // more channels, for the feed
    private static final long[] CHANNELS = {NEWS, SPACE, CODE, DESIGN};

    private static boolean isChannel(long dialog) {
        for (long id : CHANNELS) {
            if (dialog == -id) {
                return true;
            }
        }
        return false;
    }

    private static int sentId = 900000;
    private static int pts = 1;

    /** Where an invented answer goes. */
    public interface Reply {
        void answer(TLObject response);
    }

    private static Boolean on;
    private static boolean looking;

    private Demo() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("ngram_demo", Context.MODE_PRIVATE);
    }

    /** Always false in a published build, so nothing of this class is left there. */
    public static boolean on() {
        if (!BuildConfig.NGRAM_DEMO) {
            return false;
        }
        if (on == null) {
            on = prefs().getBoolean("demo", false);
        }
        return on;
    }

    /** "--es screen look": the screens of Ngram without the way to them. */
    private static org.telegram.ui.ActionBar.BaseFragment screen(String name) {
        try {
            for (String place : new String[] {"look", "admin", "fonts", "clips", "features", "sync", "guard", "extra", "feed", "chat", "glass"}) {
                try {
                    return (org.telegram.ui.ActionBar.BaseFragment) Class.forName("org.ngram." + place + "." + name).getDeclaredConstructor().newInstance();
                } catch (ClassNotFoundException | NoSuchMethodException ignore) {
                }
            }
            // "NumbersActivity5551001": a screen about a chat; the screens of media open a file laid beside for them
            final java.io.File folder = ApplicationLoader.applicationContext.getExternalFilesDir(null);
            final android.os.Bundle args = new android.os.Bundle();
            args.putLong("user_id", MARK);
            if (name.startsWith("NumbersActivity")) return new org.ngram.extra.NumbersActivity(Long.parseLong(name.substring(15)));
            if (name.startsWith("ChatCardActivity")) return new org.ngram.extra.ChatCardActivity(Long.parseLong(name.substring(16)));
            if (name.equals("SpeakActivity")) return new org.ngram.extra.SpeakActivity(new org.telegram.ui.ChatActivity(args), "Привет");
            if (name.equals("SoundActivity")) return new org.ngram.extra.SoundActivity(new java.io.File(folder, "sample.wav"), null, "Sample", "Ngram");
            if (name.equals("MosaicActivity")) return new org.ngram.extra.MosaicActivity(new java.io.File(folder, "sample.jpg"));
            if (name.equals("EffectsActivity")) return new org.ngram.extra.EffectsActivity(new java.io.File(folder, "sample.jpg"), new org.telegram.ui.ChatActivity(args));
            if (name.startsWith("WallActivity")) return new org.ngram.look.WallActivity(Long.parseLong(name.substring(12)), null);
            if (name.startsWith("Person")) {
                return new org.ngram.look.PersonActivity(Long.parseLong(name.substring(6)));
            }
        } catch (Exception e) {
            org.telegram.messenger.FileLog.e(e);
        }
        return null;
    }

    public static void onLaunch(Intent intent) {
        final int account = UserConfig.selectedAccount;
        final UserConfig config = UserConfig.getInstance(account);
        if (!on()) {
            if (intent == null || !intent.getBooleanExtra("demo", false) || config.isClientActivated()) {
                return;
            }
            // By now the app has already sent its first requests as "nobody". Their answers
            // would arrive after the made-up account appears and log it out, so the demo is
            // only switched on here and begins with the next start, from the first request.
            prefs().edit().putBoolean("demo", true).commit();
            Process.killProcess(Process.myPid());
            return;
        }
        // The emulator counts as a slow device, and on those Telegram draws no glass at all.
        // "--ez glass true" switches every effect on so that glass can be looked at there,
        // "--ez glass false" goes back to the plain look of a slow device.
        if (intent != null && intent.hasExtra("glass")) {
            LiteMode.setAllFlags(intent.getBooleanExtra("glass", false) ? LiteMode.PRESET_HIGH : LiteMode.PRESET_LOW);
        }
        // "--ez news true": the server offers the page of news to this account from the next start on
        if (intent != null && intent.getBooleanExtra("news", false)) {
            org.telegram.messenger.MessagesController.getMainSettings(account).edit().putString("news_feed", "enabled").commit();
        }
        if (intent != null && intent.getBooleanExtra("check", false)) {
            new Thread(Checks::run).start();
        }
        if (intent != null && intent.getBooleanExtra("rust", false)) {
            new Thread(RustCheck::run).start();
        }
        for (int number = 1; number <= 14; number++) {
            picture(number);
        }
        // the folder of the photos is known only later, and it changes once access to them is allowed
        org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
            for (int number = 1; number <= 5; number++) {
                picture(number);
            }
            new Thread(DemoClips::prepare).start();
        }, 2500);
        if (intent != null && intent.getBooleanExtra("story", false)) {
            org.telegram.messenger.AndroidUtilities.runOnUIThread(DemoClips::story, 6000);
        }
        if (on()) {
            final boolean plain = intent != null && intent.getBooleanExtra("plain", false);
            org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> DemoLooks.start(plain), 1500);
        }
        if (on() && intent != null && intent.getBooleanExtra("typing", false)) DemoLooks.types();
        if (intent != null && intent.hasExtra("pair")) DemoPair.start(intent.getStringExtra("pair"));
        if (on() && !looking) {
            looking = true;
            Looker.start();
        }
        if (intent != null && intent.hasExtra("screen")) {
            final String name = intent.getStringExtra("screen");
            org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
                final org.telegram.ui.ActionBar.BaseFragment last = org.telegram.ui.LaunchActivity.getSafeLastFragment();
                final org.telegram.ui.ActionBar.BaseFragment next = screen(name);
                if (last != null && next != null) {
                    last.presentFragment(next);
                }
            }, 4000);
        }
        // "--ez accounts true": two more people for the wheel of accounts, forgotten with the process
        if (intent != null && intent.getBooleanExtra("accounts", false)) {
            UserConfig.getInstance(1).setCurrentUser(user(ME + 1, "Работа", "", "ngram_demo_1"));
            MessagesController.getInstance(1).putUser(UserConfig.getInstance(1).getCurrentUser(), false);
            UserConfig.getInstance(2).setCurrentUser(user(ME + 2, "Канал", "", "ngram_demo_2"));
            MessagesController.getInstance(2).putUser(UserConfig.getInstance(2).getCurrentUser(), false);
        }
        if (config.isClientActivated()) {
            return;
        }

        final TLRPC.User me = user(ME, "Максим", "Демо", "ngram_demo");
        me.self = true;
        me.contact = true;
        me.phone = "15550100";
        me.flags |= 16;

        config.setCurrentUser(me);
        config.saveConfig(true);
        final ArrayList<TLRPC.User> users = new ArrayList<>();
        users.add(me);
        MessagesStorage.getInstance(account).putUsersAndChats(users, null, true, true);
        MessagesController.getInstance(account).putUser(me, false);
    }

    /** Requests that need no account and cannot log anyone out: language packs and app config. */
    public static boolean harmless(TLObject request, int flags) {
        if ((flags & ConnectionsManager.RequestFlagWithoutLogin) == 0) {
            return false;
        }
        final String name = request.getClass().getSimpleName();
        return name.startsWith("TL_langpack_") || name.equals("TL_help_getConfig") || name.equals("TL_help_getNearestDc");
    }

    /** Answers a request with invented data when it is one of those that fill the screens. */
    private static int asked;
    private static boolean ended;

    /** This phone and a computer; from the third question on a stranger, and the computer in another country. */
    private static TLObject sessions() {
        final org.telegram.tgnet.tl.TL_account.authorizations all = new org.telegram.tgnet.tl.TL_account.authorizations();
        asked++;
        all.authorizations.add(session(0, "Demo phone", "Ngram", "Android", "Ukraine", "Kyiv", 40));
        all.authorizations.add(session(11, "ThinkPad", "Telegram Desktop", "Windows", asked < 3 ? "Ukraine" : "Netherlands", asked < 3 ? "Kyiv" : "Amsterdam", 30));
        if (asked >= 3 && !ended) all.authorizations.add(session(12, "PC 64bit", "Telethon", "Linux", "Singapore", "", 0));
        return all;
    }

    private static TLRPC.TL_authorization session(long hash, String device, String app, String platform, String country, String region, int days) {
        final TLRPC.TL_authorization one = new TLRPC.TL_authorization();
        one.current = hash == 0;
        one.hash = hash;
        one.device_model = device;
        one.app_name = app;
        one.app_version = "1.0";
        one.platform = platform;
        one.system_version = "";
        one.country = country;
        one.region = region;
        one.ip = "192.0.2." + (hash + 1);
        one.date_active = (int) (System.currentTimeMillis() / 1000);
        one.date_created = one.date_active - days * 86400 - 60;
        return one;
    }

    public static void answer(TLObject request, Reply reply) {
        if (DemoPair.getOn()) {
            // it waits for the other phone, so not on the thread of the one who asks
            new Thread(() -> {
                final TLObject paired = DemoPair.answer(request);
                if (paired != null) reply.answer(paired);
                else alone(request, reply);
            }).start();
            return;
        }
        alone(request, reply);
    }

    static synchronized int next() {
        // after a restart the phone remembers a later number than this one
        return pts = Math.max(pts, org.telegram.messenger.MessagesStorage.getInstance(UserConfig.selectedAccount).getLastPtsValue()) + 1;
    }

    private static void alone(TLObject request, Reply reply) {
        final TLObject stored = DemoVault.answer(request);
        if (stored != null) {
            reply.answer(stored);
            return;
        }
        if (request instanceof TLRPC.TL_messages_getDialogs) {
            final TLRPC.TL_messages_getDialogs req = (TLRPC.TL_messages_getDialogs) request;
            final boolean first = req.offset_id == 0 && req.offset_date == 0 && req.folder_id != 1;
            reply.answer(first ? dialogs() : new TLRPC.TL_messages_dialogs());
        } else if (request instanceof org.telegram.tgnet.tl.TL_account.getAuthorizations) {
            reply.answer(sessions());
        } else if (request instanceof org.telegram.tgnet.tl.TL_account.resetAuthorization) {
            ended = true;
            reply.answer(new TLRPC.TL_boolTrue());
        } else if (request instanceof TLRPC.TL_messages_getHistory) {
            reply.answer(history((TLRPC.TL_messages_getHistory) request));
        } else if (request instanceof TLRPC.TL_updates_getState) {
            final TLRPC.TL_updates_state state = new TLRPC.TL_updates_state();
            state.pts = pts;
            state.qts = 0;
            state.seq = 1;
            state.date = now();
            reply.answer(state);
        } else if (request instanceof TLRPC.TL_updates_getDifference) {
            final TLRPC.TL_updates_differenceEmpty empty = new TLRPC.TL_updates_differenceEmpty();
            empty.date = now();
            empty.seq = 1;
            reply.answer(empty);
        } else if (request instanceof TLRPC.TL_messages_sendMessage) {
            final TLRPC.TL_updateShortSentMessage sent = new TLRPC.TL_updateShortSentMessage();
            sent.out = true;
            sent.id = ++sentId;
            sent.pts = next();
            sent.pts_count = 1;
            sent.date = now();
            sent.entities = ((TLRPC.TL_messages_sendMessage) request).entities;    // the real server returns them too
            reply.answer(sent);
        } else if (request instanceof TLRPC.TL_upload_saveFilePart || request instanceof TLRPC.TL_upload_saveBigFilePart) {
            reply.answer(new TLRPC.TL_boolTrue());
        } else if (request instanceof TLRPC.TL_messages_sendMedia && ((TLRPC.TL_messages_sendMedia) request).media instanceof TLRPC.TL_inputMediaUploadedDocument) {
            reply.answer(uploaded((TLRPC.TL_messages_sendMedia) request));
        } else if (request instanceof TLRPC.TL_messages_editMessage) {
            final TLRPC.Updates edited = edited((TLRPC.TL_messages_editMessage) request);
            if (edited != null) reply.answer(edited);
        } else if (request instanceof TLRPC.TL_messages_getAvailableReactions) {
            reply.answer(reactions());
        } else {
            final TLObject news = DemoNews.answer(request), clips = news != null ? news : DemoClips.answer(request);
            if (clips != null) {
                reply.answer(clips);
            }
        }
    }

    /** A file that was sent comes back as a message, with what the phone has told about it. */
    private static TLRPC.Updates uploaded(TLRPC.TL_messages_sendMedia request) {
        final TLRPC.TL_inputMediaUploadedDocument given = (TLRPC.TL_inputMediaUploadedDocument) request.media;
        final TLRPC.TL_message m = new TLRPC.TL_message();
        m.id = ++sentId;
        m.out = true;
        m.date = now();
        m.message = "";
        m.from_id = new TLRPC.TL_peerUser();
        m.from_id.user_id = ME;
        m.flags |= 256 | 512;
        m.peer_id = org.telegram.messenger.MessagesController.getInstance(UserConfig.selectedAccount).getPeer(org.telegram.messenger.DialogObject.getPeerDialogId(request.peer));
        final TLRPC.TL_messageMediaDocument media = new TLRPC.TL_messageMediaDocument();
        media.flags |= 1;
        media.document = new TLRPC.TL_document();
        media.document.id = 880_000_000L + m.id;
        media.document.dc_id = 2;
        media.document.date = m.date;
        media.document.mime_type = given.mime_type;
        media.document.attributes = given.attributes;
        media.document.file_reference = new byte[0];
        m.media = media;
        final org.telegram.tgnet.tl.TL_update.TL_updateMessageID number = new org.telegram.tgnet.tl.TL_update.TL_updateMessageID();
        number.id = m.id;
        number.random_id = request.random_id;
        final org.telegram.tgnet.tl.TL_update.TL_updateNewMessage fresh = new org.telegram.tgnet.tl.TL_update.TL_updateNewMessage();
        fresh.message = m;
        fresh.pts = next();
        fresh.pts_count = 1;
        final TLRPC.TL_updates all = new TLRPC.TL_updates();
        all.updates.add(number);
        all.updates.add(fresh);
        all.date = m.date;
        org.telegram.messenger.FileLog.d("ngram.sent " + given.mime_type + " " + given.attributes);
        return all;
    }

    /** Alice's photo with other words under it, as the server gives it back to its author. */
    private static TLRPC.Updates edited(TLRPC.TL_messages_editMessage request) {
        for (TLRPC.Message m : messages(ALICE)) {
            if (m.id != request.id || !(request.peer instanceof TLRPC.TL_inputPeerUser) || request.peer.user_id != ALICE) continue;
            m.message = request.message;
            m.entities = request.entities;
            m.flags |= 128;
            m.edit_date = now();
            m.flags |= 32768;
            final org.telegram.tgnet.tl.TL_update.TL_updateEditMessage update = new org.telegram.tgnet.tl.TL_update.TL_updateEditMessage();
            update.message = m;
            update.pts = next();
            update.pts_count = 1;
            final TLRPC.TL_updates all = new TLRPC.TL_updates();
            all.updates.add(update);
            all.date = now();
            return all;
        }
        return null;
    }

    // ---- invented data ------------------------------------------------------------------

    static int now() {
        return (int) (System.currentTimeMillis() / 1000);
    }

    /** Reactions without their animations: enough to check the gestures. */
    private static TLRPC.TL_messages_availableReactions reactions() {
        final TLRPC.TL_messages_availableReactions list = new TLRPC.TL_messages_availableReactions();
        list.hash = 1;
        for (String emoji : new String[]{"\u2764", "\uD83D\uDC4D", "\uD83D\uDC4E", "\uD83D\uDD25", "\uD83C\uDF89", "\uD83D\uDE01", "\uD83E\uDD14", "\uD83D\uDE22"}) {
            final TLRPC.TL_availableReaction reaction = new TLRPC.TL_availableReaction();
            reaction.reaction = emoji;
            reaction.title = emoji;
            reaction.static_icon = new TLRPC.TL_documentEmpty();
            reaction.appear_animation = new TLRPC.TL_documentEmpty();
            reaction.select_animation = new TLRPC.TL_documentEmpty();
            reaction.activate_animation = new TLRPC.TL_documentEmpty();
            reaction.effect_animation = new TLRPC.TL_documentEmpty();
            list.reactions.add(reaction);
        }
        return list;
    }

    private static TLRPC.User user(long id, String first, String last, String username) {
        final TLRPC.TL_user u = new TLRPC.TL_user();
        u.id = id;
        u.access_hash = id * 31;
        u.first_name = first;
        u.last_name = last;
        u.flags = 1 | 2 | 4;
        if (username != null) {
            u.username = username;
            u.flags |= 8;
        }
        return u;
    }

    static ArrayList<TLRPC.User> people() {
        final ArrayList<TLRPC.User> list = new ArrayList<>();
        final TLRPC.User me = user(ME, "Максим", "Демо", "ngram_demo");
        me.self = true;
        me.contact = true;
        me.phone = "15550100";
        me.flags |= 16;
        list.add(me);

        final TLRPC.User alice = user(ALICE, "Алиса", "Воронцова", "alice_v");
        alice.contact = true;
        final TLRPC.TL_userStatusOnline online = new TLRPC.TL_userStatusOnline();
        online.expires = now() + 600;
        alice.status = online;
        alice.flags |= 64;
        list.add(alice);

        final TLRPC.User mark = user(MARK, "Марк", "Соколов", null);
        mark.contact = true;
        list.add(mark);
        list.add(user(EVA, "Ева", "Лин", "eva_lin"));
        final TLRPC.User sasha = user(SASHA, "Саша", "Дизайн", "sasha_design");
        sasha.premium = true;
        list.add(sasha);
        return list;
    }

    static ArrayList<TLRPC.Chat> groups() {
        final ArrayList<TLRPC.Chat> list = new ArrayList<>();
        final TLRPC.TL_chat team = new TLRPC.TL_chat();
        team.id = TEAM;
        team.title = "Команда Ngram";
        team.photo = new TLRPC.TL_chatPhotoEmpty();
        team.participants_count = 4;
        team.date = now() - 86400 * 30;
        team.version = 1;
        team.default_banned_rights = new TLRPC.TL_chatBannedRights();
        team.flags |= 262144;
        list.add(team);

        final TLRPC.TL_channel news = new TLRPC.TL_channel();
        news.id = NEWS;
        news.access_hash = NEWS * 17;
        news.flags = 8192 | 64;
        news.broadcast = true;
        news.title = "Новости Ngram";
        news.username = "ngram_news";
        news.photo = new TLRPC.TL_chatPhotoEmpty();
        news.date = now() - 86400 * 60;
        list.add(news);
        list.add(channel(SPACE, "Космос сегодня", "space_today"));
        list.add(channel(CODE, "Кофе и код", "coffee_and_code"));
        final TLRPC.Chat design = channel(DESIGN, "Заметки дизайнера", null);
        design.creator = true;
        design.flags |= 1;
        list.add(design);
        return list;
    }

    static TLRPC.Chat channel(long id, String title, String username) {
        final TLRPC.TL_channel c = new TLRPC.TL_channel();
        c.id = id;
        c.access_hash = id * 17;
        c.flags = 8192;
        c.broadcast = true;
        c.title = title;
        if (username != null) {
            c.username = username;
            c.flags |= 64;
        }
        c.photo = new TLRPC.TL_chatPhotoEmpty();
        c.date = now() - 86400 * 90;
        return c;
    }

    /** One line of an invented conversation: who says it (0 = the demo user) and what. */
    private static final class Line {
        final long from;
        final String text;
        int photo;
        long album;

        Line(long from, String text) {
            this.from = from;
            this.text = text;
        }
    }

    private static Line photo(long from, String text, int number, long album) {
        final Line line = new Line(from, text);
        line.photo = number;
        line.album = album;
        return line;
    }

    /** A picture drawn on the spot and put where the app keeps downloaded photos. */
    static TLRPC.MessageMedia picture(int number) {
        final int w = number % 2 == 0 ? 960 : 1280, h = number % 2 == 0 ? 1280 : 960;
        final TLRPC.TL_photoSize size = new TLRPC.TL_photoSize();
        size.type = "y";
        size.w = w;
        size.h = h;
        size.location = new TLRPC.TL_fileLocationToBeDeprecated();
        // the same place the app works out from the photo when it reads the message from the database
        size.location.volume_id = -(880000 + number);
        size.location.local_id = size.type.charAt(0);
        size.size = 100000;

        final FileLoader loader = FileLoader.getInstance(UserConfig.selectedAccount);
        for (File file : new File[]{loader.getPathToAttach(size, true), loader.getPathToAttach(size, false)}) {
            if (file == null || file.length() > 0) {
                continue;
            }
            final int[][] skies = {{0xFF8B5CFF, 0xFF1FA2FF}, {0xFFFF8A5C, 0xFFFFD36E}, {0xFF1FA2FF, 0xFF7CE0C3}, {0xFF24365E, 0xFFE07BB0}, {0xFF2E8B57, 0xFFBFE3A5}};
            final int[] sky = skies[number % skies.length];
            final Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            final Canvas canvas = new Canvas(bitmap);
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setShader(new LinearGradient(0, 0, 0, h, sky[0], sky[1], Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
            paint.setColor(0xFFFFF3C4);
            canvas.drawCircle(w * (0.2f + number * 0.12f), h * 0.28f, 90, paint);
            paint.setColor(0x66203040);
            final android.graphics.Path hills = new android.graphics.Path();
            hills.moveTo(0, h);
            hills.lineTo(0, h * 0.7f);
            hills.lineTo(w * 0.3f, h * 0.45f);
            hills.lineTo(w * 0.55f, h * 0.72f);
            hills.lineTo(w * 0.8f, h * 0.5f);
            hills.lineTo(w, h * 0.68f);
            hills.lineTo(w, h);
            canvas.drawPath(hills, paint);
            paint.setColor(0xFFFFFFFF);
            paint.setTextSize(96);
            if (number >= 11 && number <= 17) {
                screenshot(canvas, w, h, number);
            } else if (number >= 20) {
                // something to recognise: the topic of a post without words is told by its picture
                paint.setTextSize(w * 0.8f);
                canvas.drawText(new String[]{"\uD83D\uDC08", "\uD83C\uDF55", "\uD83D\uDE97", "\uD83D\uDC36"}[number % 4], w * 0.06f, h * 0.65f, paint);
            } else {
                canvas.drawText("Фото " + number, 60, h - 80, paint);
            }
            try (FileOutputStream out = new FileOutputStream(file)) {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out);
            } catch (Exception e) {
                FileLog.e(e);
            }
            bitmap.recycle();
        }
        // the loader deletes a file whose length is not the announced one
        size.size = (int) loader.getPathToAttach(size, true).length();

        final TLRPC.TL_photo photo = new TLRPC.TL_photo();
        photo.id = 880000 + number;
        photo.access_hash = 1;
        photo.file_reference = new byte[0];
        photo.date = now() - 3600;
        photo.dc_id = 2;
        photo.sizes.add(size);
        final TLRPC.TL_messageMediaPhoto media = new TLRPC.TL_messageMediaPhoto();
        media.flags |= 1;
        media.photo = photo;
        return media;
    }

    /** Pictures with something to unwrap: a network, a wallet, a place and a number. */
    private static void screenshot(Canvas canvas, int w, int h, int number) {
        final String[][] texts = {
                {"Welcome!", "Wi-Fi: Luna Guest", "Password: sunny-day-42", "Ask us for more coffee"},
                {"Receive TON", "Your address:", "EQAAAAAAAAAAAAAAAAAAAAAA", "AAAAAAAAAAAAAAAAAAAAAM9c"},
                {"CAFE LUNA", "221 Baker Street, London", "Open until 22:00", "4.8 stars, 312 reviews"},
                {"Delivery", "+44 20 7946 0958", "Today 12:00 - 14:00", "Order 4512"},
                {"WINTER JAZZ NIGHT", "31 December 2030, 19:30", "Doors open at 18:00", "Bring your friends"},
                {"Your parcel is on its way", "RR 473 124 829 GB", "support@example.com", "Promo code: WINTER25"},
                {"Shopping list", "Milk and bread", "Oranges, 2 kg", "Candles for the tree"},
        };
        canvas.drawColor(0xFFF4F5F7);
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < 4; i++) {
            paint.setColor(0xFFFFFFFF);
            canvas.drawRoundRect(60, h * (0.1f + 0.21f * i), w - 60, h * (0.27f + 0.21f * i), 40, 40, paint);
            paint.setColor(i == 0 ? 0xFF101418 : 0xFF39424C);
            paint.setTextSize(i == 0 ? 76 : 54);
            canvas.drawText(texts[number - 11][i], 110, h * (0.205f + 0.21f * i), paint);
        }
    }

    private static Line l(long from, String text) {
        return new Line(from, text);
    }

    private static Line[] script(long dialog) {
        if (dialog == ALICE) {
            return new Line[]{
                l(ALICE, "Привет! Как тебе новая версия?"),
                l(0, "Отлично, центр функций — то, что нужно 👌"),
                l(ALICE, "Я нашла куртку за $120, а доставка €15"),
                l(0, "Это примерно 5600 грн?"),
                photo(ALICE, "Вот так выглядит до", 1, 76),
                photo(ALICE, "А так после", 2, 76),
                l(0, "Второй вариант лучше"),
                photo(ALICE, "", 3, 77),
                photo(ALICE, "", 4, 77),
                photo(ALICE, "Наши выходные", 5, 77),
                photo(ALICE, "\u200B🔥", 4, 0),
                photo(ALICE, "", 11, 0),
                photo(ALICE, "", 12, 0),
                photo(ALICE, "", 13, 0),
                photo(ALICE, "", 15, 0),
                photo(ALICE, "", 16, 0),
                photo(0, "", 17, 0),
                photo(0, "", 14, 0),
                l(ALICE, DemoLooks.card()),
                l(0, "Красиво! Где это?"),
                l(ALICE, "В Карпатах. Поедем в марте?"),
                l(ALICE, "Поезд в 18:40, билет стоит 450 грн"),
            };
        } else if (dialog == MARK) {
            return new Line[]{
                l(MARK, "Созвон в 15:00 в силе?"),
                l(0, "Да, буду"),
                l(MARK, "Ок, ссылку пришлю за пять минут"),
                l(0, "Договорились 👍"),
            };
        } else if (dialog == EVA) {
            return new Line[]{
                l(0, "Ева, отправил документы на почту"),
                l(EVA, "Получила, спасибо! Посмотрю до завтра."),
                l(EVA, "Там нужна ещё одна подпись на третьей странице"),
            };
        } else if (dialog == SASHA) {
            return new Line[]{
                l(SASHA, "Макеты готовы, смотри в Figma"),
                l(0, "Супер, гляну сегодня"),
                l(0, "Кнопку «Отправить» я бы сделал чуть крупнее"),
            };
        } else if (dialog == ME) {
            return new Line[]{
                l(0, "Список покупок: молоко, хлеб, кофе"),
                l(0, "Идея: добавить в Ngram ассистента прямо в чат"),
            };
        } else if (dialog == -TEAM) {
            return new Line[]{
                l(ALICE, "Коллеги, версия 4.0 собрана"),
                l(MARK, "Как установить плагин?"),
                l(0, "Настройки → Плагины → Установить из файла"),
                l(SASHA, "Иконок теперь двадцать, и везде буква N"),
                l(EVA, "Когда созвон по релизу?"),
                l(ALICE, "Созвон по релизу завтра в 12:00"),
                l(MARK, "Кто проверит звонки?"),
                l(0, "Я проверю сегодня вечером"),
                l(EVA, "Нужна помощь с переводом"),
                l(SASHA, "Беру украинский"),
                l(MARK, "Как установить плагин, подскажите?"),
                l(EVA, "Когда будет созвон по релизу?"),
            };
        } else if (dialog == -NEWS) {
            return new Line[]{
                l(0, "Ngram 4.0: новая основа — exteraGram и официальный Telegram 13.4.6."),
                l(0, "В настройках появился центр функций: всё лишнее выключается одним нажатием."),
                l(0, "Часть вычислений теперь на Rust. Следите за обновлениями."),
            };
        } else if (dialog == -SPACE) {
            return new Line[]{
                l(0, "Телескоп «Джеймс Уэбб» снял пару взаимодействующих галактик: на снимке видны мосты из газа и молодые звёздные скопления."),
                l(0, "Сегодня ночью — максимум метеорного потока Ориониды. Лучшее время для наблюдений — после полуночи, вдали от городских огней."),
                l(0, "Ракета вывела на орбиту ещё 23 спутника связи. Первая ступень села на плавучую платформу: это её 19-й полёт."),
                l(0, "Марсоход прошёл отметку в 30 километров и передал панораму дельты древней реки."),
            };
        } else if (dialog == -CODE) {
            return new Line[]{
                l(0, "Совет дня: прежде чем оптимизировать, измерьте. Профилировщик почти всегда показывает не то место, на которое вы думали."),
                l(0, "Вышел Kotlin с новым компилятором по умолчанию: сборка больших проектов стала заметно быстрее."),
                l(0, "Почему «работает на моей машине» — не аргумент: короткая заметка о воспроизводимых сборках и фиксировании версий зависимостей."),
            };
        } else if (dialog == -DESIGN) {
            return new Line[]{
                l(0, "Заметка 1. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Заметка 2. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Заметка 3. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Заметка 4. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Заметка 5. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Заметка 6. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Заметка 7. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Заметка 8. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Заметка 9. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Заметка 10. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Заметка 11. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Заметка 12. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Заметка 13. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Заметка 14. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Заметка 15. Хороший экран читается сверху вниз: сначала главное, потом подробности, а всё остальное прячется за одно нажатие. Так человеку не приходится искать нужное среди лишнего."),
                l(0, "Жидкое стекло — не про прозрачность, а про глубину: фон должен читаться, но не спорить с содержимым."),
                l(0, "Правило восьми: отступы, кратные восьми точкам, почти всегда выглядят аккуратнее произвольных."),
                l(0, "Хороший интерфейс не объясняет себя подписями. Если кнопке нужна инструкция, это не кнопка, а загадка."),
                l(0, "Подборка: пять бесплатных шрифтов с хорошей кириллицей для интерфейсов."),
                l(0, "Тёмная тема — это не инверсия светлой. У неё свои контрасты и свои акценты."),
            };
        }
        return new Line[0];
    }

    private static final long[] ORDER = {ALICE, -TEAM, -NEWS, MARK, -SPACE, EVA, -DESIGN, -CODE, SASHA, ME};

    /** Minutes since the last message of each dialog, in the order above. */
    private static final int[] AGE = {2, 9, 47, 130, 190, 300, 420, 900, 1500, 4300};

    /** Incoming messages not read yet, in the order above. */
    private static final int[] UNREAD = {2, 5, 1, 0, 2, 1, 14, 1, 0, 0};

    private static int baseId(long dialog) {
        for (int i = 0; i < ORDER.length; i++) {
            if (ORDER[i] == dialog) {
                return isChannel(dialog) ? 0 : (i + 1) * 1000;
            }
        }
        return 0;
    }

    private static int index(long dialog) {
        for (int i = 0; i < ORDER.length; i++) {
            if (ORDER[i] == dialog) {
                return i;
            }
        }
        return -1;
    }

    private static TLRPC.Peer peer(long dialog) {
        if (dialog == -TEAM) {
            final TLRPC.TL_peerChat p = new TLRPC.TL_peerChat();
            p.chat_id = TEAM;
            return p;
        } else if (isChannel(dialog)) {
            final TLRPC.TL_peerChannel p = new TLRPC.TL_peerChannel();
            p.channel_id = -dialog;
            return p;
        }
        final TLRPC.TL_peerUser p = new TLRPC.TL_peerUser();
        p.user_id = dialog;
        return p;
    }

    /** The whole invented conversation of a dialog, oldest first. */
    static ArrayList<TLRPC.Message> messages(long dialog) {
        final ArrayList<TLRPC.Message> list = new ArrayList<>();
        final int idx = index(dialog);
        if (idx < 0) {
            return list;
        }
        final Line[] lines = script(dialog);
        final int base = baseId(dialog);
        final int last = now() - AGE[idx] * 60;
        final int readInbox = base + lines.length - UNREAD[idx];
        for (int i = 0; i < lines.length; i++) {
            final Line line = lines[i];
            final TLRPC.TL_message m = new TLRPC.TL_message();
            m.id = base + i + 1;
            m.peer_id = peer(dialog);
            // Channels post hours apart, people answer within minutes.
            m.date = last - (lines.length - 1 - i) * (isChannel(dialog) ? 2600 + idx * 700 : 95);
            m.message = line.text;
            m.dialog_id = dialog;
            final int link = line.photo == 0 && line.text.startsWith("\u200B") ? line.text.indexOf('\u0000') : -1;
            if (link > 0) {
                final TLRPC.TL_messageEntityTextUrl card = new TLRPC.TL_messageEntityTextUrl();
                card.length = 1;
                card.url = line.text.substring(link + 1);
                m.message = line.text.substring(0, link);
                m.entities.add(card);
                m.flags |= 128;
            }
            if (line.photo != 0) {
                m.media = picture(line.photo);
                m.flags |= 512;
                if (line.text.startsWith("\u200B")) {
                    final TLRPC.TL_messageEntityTextUrl scratch = new TLRPC.TL_messageEntityTextUrl();
                    scratch.length = 1;
                    scratch.url = "https://github.com/Neizvestnyi22/Ngram#scratch=3";
                    m.entities.add(scratch);
                    m.flags |= 128;
                    m.media.spoiler = true;
                }
                if (line.album != 0) {
                    m.grouped_id = line.album;
                    m.flags |= 131072;
                }
            }
            if (isChannel(dialog)) {
                m.post = true;
                m.views = 1200 + i * 310;
                m.forwards = 4 + i;
                m.flags |= 1024;
                m.unread = m.id > readInbox;
            } else {
                final boolean mine = line.from == 0;
                final TLRPC.TL_peerUser from = new TLRPC.TL_peerUser();
                from.user_id = mine ? ME : line.from;
                m.from_id = from;
                m.flags |= 256;
                m.out = mine;
                // My own last message to Sasha has not been read on the other side yet.
                m.unread = mine ? (dialog == SASHA && i == lines.length - 1) : m.id > readInbox;
            }
            list.add(m);
        }
        return list;
    }

    private static TLRPC.TL_messages_dialogs dialogs() {
        final TLRPC.TL_messages_dialogs res = new TLRPC.TL_messages_dialogs();
        res.users.addAll(people());
        res.chats.addAll(groups());
        for (int i = 0; i < ORDER.length; i++) {
            final long id = ORDER[i];
            final ArrayList<TLRPC.Message> all = messages(id);
            if (all.isEmpty()) {
                continue;
            }
            final TLRPC.Message top = all.get(all.size() - 1);
            final TLRPC.TL_dialog d = new TLRPC.TL_dialog();
            d.id = id;
            d.peer = peer(id);
            d.top_message = top.id;
            d.unread_count = UNREAD[i];
            d.read_inbox_max_id = top.id - UNREAD[i];
            d.read_outbox_max_id = id == SASHA ? top.id - 1 : top.id;
            d.notify_settings = new TLRPC.TL_peerNotifySettings();
            d.last_message_date = top.date;
            if (isChannel(id)) {
                d.pts = 1;
                d.flags |= 1;
            }
            res.dialogs.add(d);
            res.messages.add(top);
        }
        res.count = res.dialogs.size();
        return res;
    }

    private static long dialogOf(TLRPC.InputPeer peer) {
        if (peer instanceof TLRPC.TL_inputPeerSelf) {
            return ME;
        } else if (peer == null) {
            return 0;
        } else if (peer.channel_id != 0) {
            return -peer.channel_id;
        } else if (peer.chat_id != 0) {
            return -peer.chat_id;
        }
        return peer.user_id;
    }

    private static TLRPC.messages_Messages history(TLRPC.TL_messages_getHistory req) {
        final TLRPC.TL_messages_messages res = new TLRPC.TL_messages_messages();
        final ArrayList<TLRPC.Message> all = messages(dialogOf(req.peer));
        Collections.reverse(all);   // newest first, as the server returns it
        int start = 0;
        if (req.offset_id > 0) {
            while (start < all.size() && all.get(start).id >= req.offset_id) {
                start++;
            }
        }
        start = Math.max(0, start + req.add_offset);
        final int limit = req.limit > 0 ? req.limit : 20;
        for (int i = start; i < all.size() && res.messages.size() < limit; i++) {
            res.messages.add(all.get(i));
        }
        res.users.addAll(people());
        res.chats.addAll(groups());
        res.count = all.size();
        return res;
    }
}
