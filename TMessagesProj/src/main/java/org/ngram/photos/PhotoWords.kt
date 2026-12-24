/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.photos

/** The model names things in English: this turns Russian, Ukrainian and English words of a search into its labels. */
object PhotoWords {

    private val WORDS = """
        cat=кот,кошк,кіт,кішк,котен,котик,kitten
        dog=собак,пес,щен,пёс,цуцен,puppy
        bird=птиц,птах,попуга,голуб
        horse=лошад,конь,кінь,коня
        butterfly=бабоч,метелик
        insect=насеком,комах,жук
        food=еда,еду,їжа,їжу,блюд,страв,обед,ужин,завтрак,meal
        pizza=пицц,піц
        cake=торт
        dessert=десерт,сладк,солодк,пирожн
        fast food=бургер,фастфуд,burger
        sushi=суши,суші,ролл,рол
        fruit=фрукт,яблок,яблук,банан
        vegetable=овощ,овоч
        coffee=кофе,кава,каву
        cup=чашк,кружк,mug
        juice=сок,сік
        alcohol=алкогол,вино,пиво,beer,wine
        car=машин,авто,тачк
        vehicle=транспорт,машин,авто
        motorcycle=мотоцикл,мото,байк
        bicycle=велосипед,bike
        bus=автобус
        train=поезд,потяг
        airplane=самолет,самолёт,літак,plane
        aircraft=самолет,самолёт,літак
        boat=лодк,корабл,човен,ship
        road=дорог,трасс
        building=здани,будин,будів,дом
        house=дом,будинок,хата,home
        skyscraper=небоскреб,небоскрёб,хмарочос
        bridge=мост,міст
        tower=башн,веж
        room=комнат,кімнат
        bedroom=спальн
        kitchen=кухн
        bathroom=ванн
        couch=диван,sofa
        chair=стул,стілец,кресл,крісл
        desk=стол,стіл,парт,table
        computer=компьютер,комп'ютер,ноутбук,ноут,laptop,пк
        mobile phone=телефон,смартфон,phone
        television=телевизор,телевізор,tv
        window=окн,вікн,подоконник,підвіконн
        windowsill=подоконник,підвіконн
        beach=пляж,море
        sea=море,океан,ocean
        lake=озер
        river=река,реч,річк
        waterfall=водопад,водоспад
        mountain=гора,горы,горе,горах,гори,гірськ
        forest=лес,ліс,woods
        tree=дерев
        plant=растен,рослин
        flower=цвет,квіт,букет,роз
        petal=цвет,квіт,лепест,пелюст
        garden=сад
        grass=трав
        sky=небо
        cloud=облак,хмар
        sunset=закат,захід
        snow=снег,сніг,зима
        ice=лед,лёд,лід
        rain=дождь,дощ
        fire=огонь,вогонь,костер,костёр
        fireworks=салют,фейерверк,феєрверк
        night=ночь,ніч
        moon=луна,місяць
        star=звезд,зірк
        person=человек,люд,людин,people
        crowd=толп,натовп
        baby=малыш,младенец,немовл
        child=ребен,ребён,дитин,дет,діт,kid
        smile=улыб,посмішк
        selfie=селфи,селфі
        hand=рук
        eyelash=глаз,ресниц,очі,eye
        hair=волос,прическ,зачіск
        beard=бород
        glasses=очки,окуляр
        sunglasses=очки,окуляр
        dress=плать,сукн
        jacket=куртк
        jeans=джинс
        shoe=обувь,взут,кроссовк,кросівк,туфл,sneaker
        hat=шапк,шляп,капелюх,кепк
        jewellery=украшен,прикрас,кольц,кільц,ring
        watch=часы,годинник
        clock=часы,годинник
        bag=сумк,рюкзак
        toy=игрушк,іграшк
        doll=кукл,ляльк
        plush=плюш,мягк,м'як
        ball=мяч,м'яч
        soccer=футбол,football
        basketball=баскетбол
        sports=спорт
        gym=спортзал,качалк
        swimming=плава,бассейн,басейн
        swimming pool=бассейн,басейн,pool
        dance=танц,танец
        concert=концерт
        musical instrument=гитар,гітар,пианин,піаніно,інструмент
        guitar=гитар,гітар
        piano=пианин,піаніно,рояль
        wedding=свадьб,весіл
        bride=невест,нареч
        party=вечерин,праздник,вечірк,свят
        birthday=день рождения,день народж
        christmas=рождеств,різдв,елк,ёлк,ялинк
        christmas tree=елк,ёлк,ялинк
        balloon=шарик,кульк
        gift=подар
        paper=бумаг,папір,документ
        receipt=чек,квитанц
        text=текст,надпис,напис
        font=текст,надпис,напис
        screenshot=скрин,скриншот,скріншот
        handwriting=почерк,рукопис,записк
        drawing=рисунок,рисунк,малюн
        cartoon=мульт,cartoon,аниме,аніме,anime
        poster=плакат,постер,афиш,афіш
        book=книг,книж
        money=деньг,грош
        cash=деньг,грош
        flag=флаг,прапор
        statue=стату
        museum=музей,музе
        church=церк,храм
        school=школ
        stadium=стадион,стадіон
        restaurant=ресторан,кафе,cafe
        shop=магазин,крамниц
    """.trimIndent().lines().associate { line -> line.substringBefore('=').trim() to line.substringAfter('=').split(',') }

    private val SKIP = setOf("на", "в", "с", "со", "и", "у", "з", "та", "і", "до", "из", "the", "a", "an", "on", "in", "with", "of", "and", "фото", "photo")

    /** One set of labels for each word that says something. A word that is not in the list is taken as a label itself. */
    fun find(query: String): List<Set<String>> = query.lowercase().split(Regex("[\\s,.;!?]+"))
        .filter { it.length > 1 && it !in SKIP }
        .mapNotNull { word ->
            val labels = WORDS.filter { (label, stems) -> label == word || label.split(' ').any { it == word || "${it}s" == word } || stems.any { word.startsWith(it) && word.length - it.length <= (if (it.length < 4) 2 else 4) } }.keys
            labels.ifEmpty { if (word.all { it in 'a'..'z' }) setOf(word, word.removeSuffix("s")) else null }
        }

    fun knows(query: String) = find(query).isNotEmpty()
}
