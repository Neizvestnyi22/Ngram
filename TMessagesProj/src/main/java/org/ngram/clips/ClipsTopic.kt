/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.telegram.messenger.LocaleController
import org.telegram.messenger.R

/** What public posts can be about. The tags are what Telegram is asked for, in the language of the app. */
enum class ClipsTopic(val title: Int, private val en: String, private val ru: String, private val uk: String,
    /** The wider topic that this one belongs to; the same pairs as in topics.rs. */
    val wider: ClipsTopic? = null) {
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
    INSPIRATION(R.string.NgramTopicInspiration, "inspiration,motivation,success", "вдохновение,мотивация,успех", "натхнення,мотивація,успіх"),
    CODE(R.string.NgramTopicCode, "programming,coding,python", "программирование,код,python", "програмування,код,python", TECH),
    SPACE(R.string.NgramTopicSpace, "space,nasa,astronomy", "космос,астрономия,spacex", "космос,астрономія,spacex", SCIENCE),
    FOOTBALL(R.string.NgramTopicFootball, "football,soccer,goals", "футбол,голы,лигачемпионов", "футбол,голи,лігачемпіонів", SPORT),
    FITNESS(R.string.NgramTopicFitness, "fitness,workout,gym", "фитнес,тренировка,йога", "фітнес,тренування,йога", SPORT),
    PHOTO(R.string.NgramTopicPhoto, "photography,photographer,photo", "фотография,фотограф,фото", "фотографія,фотограф,фото", ART),
    ARCHITECTURE(R.string.NgramTopicArchitecture, "architecture,architect,building", "архитектура,архитектор,урбанистика", "архітектура,архітектор,урбаністика", ART),
    BEAUTY(R.string.NgramTopicBeauty, "makeup,skincare,nails", "макияж,маникюр,косметика", "макіяж,манікюр,косметика", FASHION),
    GARDEN(R.string.NgramTopicGarden, "garden,gardening,plants", "сад,дача,огород", "сад,дача,город", NATURE),
    MOTO(R.string.NgramTopicMoto, "motorcycle,bikers,motocross", "мото,мотоцикл,байкеры", "мото,мотоцикл,байкери", CARS),
    TRANSPORT(R.string.NgramTopicTransport, "aviation,trains,ships", "авиация,поезда,корабли", "авіація,потяги,кораблі"),
    WEATHER(R.string.NgramTopicWeather, "weather,storm,forecast", "погода,ураган,стихия", "погода,ураган,стихія"),
    LAW(R.string.NgramTopicLaw, "law,lawyer,legal", "право,юрист,законы", "право,юрист,закони"),
    JOBS(R.string.NgramTopicJobs, "jobs,career,hiring", "работа,карьера,вакансии", "робота,карєра,вакансії", BUSINESS),
    SHOPPING(R.string.NgramTopicShopping, "unboxing,shopping,finds", "распаковка,покупки,находки", "розпакування,покупки,знахідки"),
    LANGUAGES(R.string.NgramTopicLanguages, "english,languages,vocabulary", "английский,языки,английскийязык", "англійська,мови,англійськамова", EDUCATION),
    THEATRE(R.string.NgramTopicTheatre, "theatre,musical,stage", "театр,спектакль,мюзикл", "театр,вистава,мюзикл"),
    CARTOONS(R.string.NgramTopicCartoons, "cartoon,animation,comics", "мультфильмы,анимация,комиксы", "мультфільми,анімація,комікси"),
    CALM(R.string.NgramTopicCalm, "asmr,satisfying,relaxing", "асмр,залипательно,релакс", "асмр,релакс,заспокійливе"),
    FISHING(R.string.NgramTopicFishing, "fishing,hunting,outdoors", "рыбалка,охота,спиннинг", "риболовля,полювання,спінінг", NATURE),
    EXTREME(R.string.NgramTopicExtreme, "extreme,parkour,skateboarding", "экстрим,паркур,трюки", "екстрим,паркур,трюки", SPORT),
    MARKETING(R.string.NgramTopicMarketing, "marketing,smm,advertising", "маркетинг,smm,реклама", "маркетинг,smm,реклама", BUSINESS),
    MYSTERY(R.string.NgramTopicMystery, "mystery,paranormal,truecrime", "мистика,тайны,загадки", "містика,таємниці,загадки"),
    CRAFTS(R.string.NgramTopicCrafts, "handmade,crafts,crochet", "рукоделие,ручнаяработа,вязание", "рукоділля,ручнаробота,вязання", DIY),
    TALKS(R.string.NgramTopicTalks, "podcast,interview,talk", "подкаст,интервью,беседа", "подкаст,інтервю,розмова"),

    /** None of the others: for a channel people say so themselves, for a post it means that nothing has told its topic. */
    OTHER(R.string.NgramTopicOther, "interesting,random,video", "интересное,разное,видео", "цікаве,різне,відео");

    val tags: List<String>
        get() = when (LocaleController.getInstance().currentLocale.language) {
            "ru", "be", "kk" -> ru
            "uk" -> uk
            else -> en
        }.split(',')

    companion object {
        /** By their names in the language of the app; "other" is the last. */
        val sorted: List<ClipsTopic> get() = java.text.Collator.getInstance().let { order -> entries.sortedWith { a, b -> if ((a == OTHER) != (b == OTHER)) (if (a == OTHER) 1 else -1) else order.compare(LocaleController.getString(a.title), LocaleController.getString(b.title)) } }

        /** The interests that the News of Telegram name in the app. Others may come from the server. */
        val NEWS_TAB = listOf(AI, PSYCHOLOGY, POLITICS, CRYPTO, BIOTECH, GAMES, SPORT, HEALTH, INSPIRATION)

        private val HASHTAG = Regex("#([\\p{L}\\p{N}_]+)")
        private val byTag by lazy {
            HashMap<String, ClipsTopic>().apply { for (topic in ClipsTopic.entries) for (tag in "${topic.en},${topic.ru},${topic.uk}".split(',')) putIfAbsent(tag, topic) }
        }

        /** An advertisement, see topics.rs. The other numbers are the places in this list: they must stay the same there. */
        const val SPAM = -2

        fun at(number: Int) = entries.getOrNull(number)

        private val byName by lazy { entries.associateBy { it.name } }

        fun named(name: String): ClipsTopic? = byName[name]

        /** By the hashtags of a post, in any of the languages. */
        fun of(text: String?): ClipsTopic? {
            if (text.isNullOrEmpty() || '#' !in text) return null
            return HASHTAG.findAll(text).firstNotNullOfOrNull { byTag[it.groupValues[1].lowercase()] }
        }
    }
}
