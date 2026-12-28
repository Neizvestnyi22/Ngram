/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.debug;

import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_feed;

import java.util.ArrayList;

/** Posts for the "News" page of the demo: one of each kind that its filters tell apart. */
final class DemoNews {
    private static final int FIRST = 7001;
    private static final String SAME = "Марсоход прошёл отметку в 30 километров и передал новые снимки кратера, на которых видны следы древней реки и слои глины";
    private static final String LONG = "Как устроены цвета в интерфейсах. Тёмная тема — это не инверсия светлой: у неё свои уровни яркости, свои акценты и свои правила контраста. ";

    private static TLRPC.TL_message post(int number, long channel, int minutes, int views, int liked, String text, TLRPC.MessageMedia media, long album) {
        final TLRPC.TL_message m = new TLRPC.TL_message();
        m.id = FIRST + number;
        final TLRPC.TL_peerChannel peer = new TLRPC.TL_peerChannel();
        peer.channel_id = channel;
        m.peer_id = peer;
        m.dialog_id = -channel;
        m.post = true;
        m.date = Demo.now() - minutes * 60;
        m.views = views;
        m.forwards = liked / 4;
        m.flags |= 1024 | 512;
        m.message = "";
        DemoClips.format(m, text);
        if (media != null) m.media = media;
        if (album != 0) {
            m.grouped_id = album;
            m.flags |= 131072;
        }
        final TLRPC.TL_messageReactions reactions = new TLRPC.TL_messageReactions();
        final TLRPC.TL_reactionCount count = new TLRPC.TL_reactionCount();
        final TLRPC.TL_reactionEmoji heart = new TLRPC.TL_reactionEmoji();
        heart.emoticon = "\u2764";
        count.reaction = heart;
        count.count = liked;
        reactions.results.add(count);
        m.reactions = reactions;
        m.flags |= 1048576;
        final TLRPC.TL_messageReplies replies = new TLRPC.TL_messageReplies();
        replies.replies = liked / 10;
        m.replies = replies;
        m.flags |= 8388608;
        return m;
    }

    private static ArrayList<TLRPC.Message> posts() {
        final StringBuilder many = new StringBuilder();
        for (int i = 0; i < 24; i++) many.append(LONG);
        final ArrayList<TLRPC.Message> all = new ArrayList<>();
        all.add(post(20, Demo.NEWS, 4, 1800, 40, "Вышла **Ngram 4.3**: лента новостей с фильтрами, 60 новых функций и бейджи.", null, 0));
        all.add(post(19, Demo.SPACE, 15, 52000, 900, SAME, Demo.picture(3), 0));
        all.add(post(18, Demo.CODE, 22, 9100, 12, SAME + ". Подписывайтесь @coffee_and_code", null, 0));
        all.add(post(17, Demo.CODE, 40, 3000, 5, "Скидка 50% на курсы программирования. Реклама. ООО «Пример», erid: 2VtzqwExample", null, 0));
        all.add(post(16, Demo.DESIGN, 65, 640, 210, many.toString(), null, 0));
        all.add(post(15, Demo.SPACE, 90, 31000, 300, "", Demo.picture(4), 0));
        all.add(post(14, Demo.SPACE, 130, 47000, 1500, "Альбом недели: закаты разных планет", Demo.picture(5), 77));
        all.add(post(13, Demo.SPACE, 130, 47000, 0, "", Demo.picture(1), 77));
        all.add(post(12, Demo.CODE, 200, 7000, 80, "Полезная статья о Rust на Android: https://example.com/rust-android", null, 0));
        all.add(post(11, Demo.NEWS, 320, 1500, 25, "Ок", null, 0));
        all.add(post(10, Demo.DESIGN, 1700, 900, 44, "Кнопку «Отправить» я бы сделал чуть крупнее, вот почему это важно для больших телефонов", null, 0));
        return all;
    }

    static TLObject answer(TLObject request) {
        if (request instanceof TL_feed.TL_feed_getFeed) {
            final TL_feed.TL_feedMessages feed = new TL_feed.TL_feedMessages();
            feed.settings = new TL_feed.FeedSettings();
            if (((TL_feed.TL_feed_getFeed) request).offset_position == null) feed.messages.addAll(posts());
            feed.chats.addAll(Demo.groups());
            return feed;
        }
        if (request instanceof TL_feed.TL_feed_getForYou) {
            final TL_feed.ForYouFeed feed = new TL_feed.ForYouFeed();
            for (TLRPC.Message post : posts()) {
                if (post.grouped_id != 0) continue;
                final TL_feed.TL_feedItemMessage item = new TL_feed.TL_feedItemMessage();
                item.message = post;
                feed.items.add(item);
            }
            feed.chats.addAll(Demo.groups());
            return feed;
        }
        return null;
    }
}
