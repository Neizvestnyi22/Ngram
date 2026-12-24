/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.telegram.messenger.LocaleController
import org.telegram.messenger.R

/** What public posts can be about. The tags are what Telegram is asked for, in the language of the app. */
enum class ClipsTopic(val title: Int, private val en: String, private val ru: String, private val uk: String) {
    NEWS(R.string.NgramTopicNews, "news,breaking,world", "новости,главное,события", "новини,головне,події"),
    HUMOR(R.string.NgramTopicHumor, "memes,funny,humor", "юмор,мемы,смешно", "гумор,меми,смішно"),
    TECH(R.string.NgramTopicTech, "tech,gadgets,robots", "технологии,гаджеты,роботы", "технології,гаджети,роботи"),
    SCIENCE(R.string.NgramTopicScience, "science,space,physics", "наука,космос,физика", "наука,космос,фізика"),
    GAMES(R.string.NgramTopicGames, "games,gaming,playstation", "игры,геймплей,геймеры", "ігри,геймплей,геймери"),
    MOVIES(R.string.NgramTopicMovies, "movies,cinema,trailer", "кино,фильмы,сериалы", "кіно,фільми,серіали"),
    MUSIC(R.string.NgramTopicMusic, "music,live,newmusic", "музыка,концерт,новинки", "музика,концерт,новинки"),
    SPORT(R.string.NgramTopicSport, "sport,football,fitness", "спорт,футбол,фитнес", "спорт,футбол,фітнес"),
    TRAVEL(R.string.NgramTopicTravel, "travel,mountains,sea", "путешествия,горы,море", "подорожі,гори,море"),
    FOOD(R.string.NgramTopicFood, "food,recipes,cooking", "рецепты,еда,кулинария", "рецепти,їжа,кулінарія"),
    ANIMALS(R.string.NgramTopicAnimals, "cats,dogs,animals", "животные,котики,собаки", "тварини,котики,собаки"),
    ART(R.string.NgramTopicArt, "art,design,photography", "искусство,дизайн,фотография", "мистецтво,дизайн,фотографія"),
    CARS(R.string.NgramTopicCars, "cars,auto,tuning", "авто,машины,тюнинг", "авто,машини,тюнінг"),
    DIY(R.string.NgramTopicDiy, "diy,lifehack,howto", "лайфхак,своимируками,советы", "лайфхак,своїмируками,поради"),
    POLITICS(R.string.NgramTopicPolitics, "politics,elections,government", "политика,выборы,парламент", "політика,вибори,парламент"),
    BUSINESS(R.string.NgramTopicBusiness, "business,finance,economy", "бизнес,финансы,экономика", "бізнес,фінанси,економіка"),
    CRYPTO(R.string.NgramTopicCrypto, "crypto,bitcoin,blockchain", "криптовалюта,биткоин,блокчейн", "криптовалюта,біткоїн,блокчейн"),
    HEALTH(R.string.NgramTopicHealth, "health,medicine,wellness", "здоровье,медицина,врач", "здоровя,медицина,лікар"),
    FASHION(R.string.NgramTopicFashion, "fashion,beauty,makeup", "мода,красота,макияж", "мода,краса,макіяж"),
    EDUCATION(R.string.NgramTopicEducation, "education,learning,english", "образование,учеба,английский", "освіта,навчання,англійська"),
    BOOKS(R.string.NgramTopicBooks, "books,reading,poetry", "книги,литература,стихи", "книги,література,вірші"),
    PSYCHOLOGY(R.string.NgramTopicPsychology, "psychology,relationships,selfcare", "психология,отношения,саморазвитие", "психологія,стосунки,саморозвиток"),
    HISTORY(R.string.NgramTopicHistory, "history,archaeology,ancient", "история,археология,прошлое", "історія,археологія,минуле"),
    FAMILY(R.string.NgramTopicFamily, "family,parenting,kids", "семья,дети,родители", "сімя,діти,батьки"),
    NATURE(R.string.NgramTopicNature, "nature,flowers,ocean", "природа,цветы,океан", "природа,квіти,океан"),
    ANIME(R.string.NgramTopicAnime, "anime,manga,cosplay", "аниме,манга,косплей", "аніме,манга,косплей"),
    STARS(R.string.NgramTopicStars, "celebrity,showbiz,interview", "звезды,шоубизнес,интервью", "зірки,шоубізнес,інтервю"),
    HOME(R.string.NgramTopicHome, "interior,home,decor", "интерьер,дом,ремонт", "інтерєр,дім,ремонт"),
    DANCE(R.string.NgramTopicDance, "dance,choreography,ballet", "танцы,хореография,балет", "танці,хореографія,балет"),
    AI(R.string.NgramTopicAi, "ai,chatgpt,neuralnetwork", "нейросети,ии,chatgpt", "нейромережі,ші,chatgpt"),
    BIOTECH(R.string.NgramTopicBiotech, "biotech,genetics,longevity", "биотехнологии,генетика,долголетие", "біотехнології,генетика,довголіття"),
    INSPIRATION(R.string.NgramTopicInspiration, "inspiration,motivation,success", "вдохновение,мотивация,успех", "натхнення,мотивація,успіх");

    val tags: List<String>
        get() = when (LocaleController.getInstance().currentLocale.language) {
            "ru", "be", "kk" -> ru
            "uk" -> uk
            else -> en
        }.split(',')

    companion object {
        /** The interests that the News of Telegram name in the app. Others may come from the server. */
        val NEWS_TAB = listOf(AI, PSYCHOLOGY, POLITICS, CRYPTO, BIOTECH, GAMES, SPORT, HEALTH, INSPIRATION)

        private val HASHTAG = Regex("#([\\p{L}\\p{N}_]+)")
        private val byTag by lazy {
            HashMap<String, ClipsTopic>().apply { for (topic in ClipsTopic.entries) for (tag in "${topic.en},${topic.ru},${topic.uk}".split(',')) putIfAbsent(tag, topic) }
        }

        /** An advertisement, see topics.rs. The other numbers are the places in this list: they must stay the same there. */
        const val SPAM = -2

        fun at(number: Int) = entries.getOrNull(number)

        /** By the hashtags of a post, in any of the languages. */
        fun of(text: String?): ClipsTopic? {
            if (text.isNullOrEmpty() || '#' !in text) return null
            return HASHTAG.findAll(text).firstNotNullOfOrNull { byTag[it.groupValues[1].lowercase()] }
        }
    }
}
