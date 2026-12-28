//! What a post is about, by its words. Counted on the phone. The numbers are the places in ClipsTopic.kt.

use std::collections::HashMap;
use std::sync::OnceLock;

pub const NONE: i32 = -1;
/// An advertisement, or somebody who puts every popular tag under a post.
pub const SPAM: i32 = -2;

/// Beginnings of words; with `=` the whole word only; with `~` too, but it needs another one; with `!` it means the topic almost by itself.
const TOPICS: [&str; 57] = [
    // news
    "!новост =новини =новина =новину =новин =новинах !breaking =news событи =подія =події =подій главно головн суд полици поліц протест кризис криз \
     заяви заявл сообщи повідом источник джерел происшеств дтп пожар пожеж !землетряс !землетрус мэр мер police court reported \
     statement officials крупнейш погибл пострада постражд обстрел обстріл =срочно =терміново эвакуац евакуац",
    // humour
    "=мем =мемы =мемов =мемас =мемасы =меми =мемів !юмор !гумор !meme !анекдот =ржу =лол =lol =lmao смешн смішн ржач угар прикол жиза funny humor humour joke шутк жарт смеялс сміявс хаха ахаха hilarious comedy стендап комедіант",
    // technology
    "!гаджет !смартфон !iphone !android !gadget технолог приложен застосунок програм код ноутбук процессор процесор видеокарт відеокарт компьютер \
     комп'ютер айфон самсунг samsung apple google xiaomi обновлени оновлен software robot =робот =роботы =робота-пылесоса =роботов =роботів tech laptop startup стартап ios windows linux хакер браузер камер аккумулятор батаре bluetooth ",
    // science and nature
    "!наук !космос !астроном !science !physics !nasa !телескоп ученые учёны вчені вчен исследовани дослідж планет галакт ракет spacex марс луна физик фізик хими хімі биолог біолог эксперимент \
     експеримент открыти відкритт research scientist universe space planet galaxy вселенн всесвіт эволюц еволюц динозавр затмен затемн метеор спутник атом",
    // games
    "!геймер !геймпле !gaming !gameplay !playstation !xbox !nintendo !steam !minecraft !майнкрафт !dota !roblox !fortnite !gta =игра =игры =игре =игру =игр =гра =гри =грі =гру =ігри =game =games ps5 cs2 \
     кс2 консол прохожден проходжен летспле стрим стрім стример стрімер киберспорт кіберспорт esports =босс =босса =бос моды шутер shooter геймпад rpg мультиплеер speedrun",
    // films
    "!кино =кіно !фильм !фільм !сериал !серіал !трейлер !movie !cinema !netflix !trailer актёр актер актор режисс режис премьер прем'єр сезон серия серію серия actor director film marvel марвел экранизац \
     екранізац персонаж кинотеатр кінотеатр oscar оскар hbo сюжет",
    // music
    "!музык !музик !music !концерт !concert !альбом !гитар !гітар !guitar !кавер !cover песн пісн песен пісень трек track song album певец певиц співак співачк singer band группа гурт рэп реп rap рок rock dj \
     синтезатор пианино піаніно фортепиан piano барабан drum вокал vocal мелоди мелоді melody spotify плейлист playlist ремикс remix клип кліп",
    // sport
    "!спорт !футбол !football !soccer !баскетбол !basketball !хокке !хоке !hockey !теннис !теніс !tennis !fitness !фитнес !фітнес !nba !ufc !бокс !мма матч гол голы гола тренир трену тренер чемпион чемпіон лига ліга \
     =goal =goals match !workout gym олимп олімп бег біг марафон marathon runner команд турнир турнір мяч м'яч вратар воротар пенальти пенальті штанг присед champion league =реал барселон ronaldo месси",
    // travel
    "!путешеств !подорож !travel =booking !туризм !турист !отель !готель !горы =горах =гори =горах =море =моря =морю поход похід маршрут остров острів карпат альп !пляж !beach mountain hiking trip island hotel \
     рейс перелет переліт авиабилет авіаквит =виза =визы =визу =віза =страна =страны =стран =стране країн европ європ турци туреччин египет єгипет таиланд italy япони японі водопад водоспад закат захід рассвет світанок кемпинг camping экскурс екскурс",
    // food
    "!рецепт !кулинар !кулінар !recipe !cooking !food !cuisine =еда =еду =еды =їжа =їжу =food готов готує приготов приготув блюд страв кухн ресторан тесто тісто пицц піц pizza !торт !cake десерт dessert суп борщ салат мяс м'яс meat \
     сыр сир cheese курица курк chicken соус sauce запека запіка духовк масл олі сахар цукор мук борошн ужин вечеря завтрак сніданок dinner delicious вкусн смачн выпечк випічк шашлык паст pasta kitchen chef",
    // animals
    "!котик !котён !котен !кошк !кішк !кошен !собак !щен =пёс =пес =псы =пса =кіт =кота !животн !тварин !puppy !kitten =кот =коты =коту =коти =котам =cat =cats =dog =dogs !animal хвост хвіст лап мурч мурч попуга папуг хомяк хом'як \
     кролик енот єнот лис лисиц лиса fox зоопарк zoo ветеринар порода породи pet pets медвед ведмід тигр tiger лев lion слон elephant дельфин панд panda птиц птах bird лошад кінь horse мяу гав",
    // art
    "!искусств !мистецтв !дизайн !design !фотограф !photograph !живопис !рисун !рисую !малюн !малюю !drawing !illustrat !иллюстрац !ілюстрац =art =арт картин художник художниц artist painting скульптур sculpture \
     выстав вистав музей museum галере gallery акварел watercolor портрет portrait кадр снимок знімок логотип шрифт архитектур архітектур architecture композиц эскиз ескіз краск фарб gallery холст полотн figma",
    // cars
    "=авто !автомоб !автосалон !автоспорт !тюнинг !тюнінг !bmw !бмв !audi !ауди !mercedes !мерседес !toyota !тойот !tesla !тесла !porsche !порше !ferrari !drift !дрифт =car =cars машин мотор двигател двигун engine гонк гонщик racing лошадин \
     =лс кінськ кузов шин wheel колёс колес бензин дизел diesel !электромоб !електромоб седан suv внедорож позашлях мотоцикл motorcycle motorbike турбо turbo разгон салон коробк передач водит водій пробег пробіг",
    // tips
    "!лайфхак !lifehack !своимирук !своїмирук !diy !howto !handmade =совет =советы =порада =поради способ спосіб инструкц інструкц ремонт починит полагодит сделать зробит мастер-класс поделк саморобк клей ножниц \
     ножиц дрель дриль уборк прибиран tips tip tutorial guide hack крафт craft вязан в'язан шить пошит wood дерев =полка =полку =полки краска стен стін пятн плям чист cleaning organize",
    // politics
    "!политик !політик !politic !парламент !parliament !депутат =выборы =выборов =выборах =вибори =виборів election президент president министр міністр minister правительств уряд government ~закон ~закона ~законы ~закону законопроект \
     санкци sanction дипломат diplomat посольств embassy переговор оппозиц опозиц opposition партия партии партія партії референдум referendum кремл верховн госдум ~дума ~думы ~рада ~ради сенат senat senate congress конгресс \
     голосован голосуван ~vote ~votes voters саммит саміт summit =нато =nato =оон евросоюз євросоюз кандидат коалиц коаліц",
    // business and the economy
    "!бизнес !бізнес !business !экономик !економік !econom !финанс !фінанс !financ !инвест !інвест !invest валют доллар долар ~евро ~євро рубл гривн бирж бірж ~stock ~stocks ~market ~markets акции акций акцій =акції инфляц інфляц inflation \
     =ввп =gdp банк bank ипотек іпотек mortgage налог податк бюджет budget предпринимател підприєм entrepreneur компани компані company выручк revenue доход дохід прибыл прибут profit продаж sales маркетинг marketing карьер кар'єр career \
     ваканси ваканс зарплат salary экспорт експорт нефт нафт =цб нацбанк =ceo бренд brand",
    // crypto
    "!биткоин !біткоїн !біткоін !bitcoin =btc =eth =ethereum !эфириум !ефіріум !крипт !crypto !блокчейн !blockchain !toncoin =nft стейблкоин stablecoin майнинг майнінг токен token ~кошелёк ~кошелек ~гаманець wallet =defi альткоин altcoin \
     binance бинанс халвинг halving web3 solana",
    // health
    "=здоровье =здоровья =здоровью =здоров'я =здоров'ю !health !медицин !medicin !medical !врач !лікар !doctor болезн хвороб disease симптом symptom лечени лікуван treatment витамин вітамін vitamin иммунитет імунітет immun ~давление ~давления \
     сердц серц ~сон ~сна sleep вирус вірус virus прививк вакцин vaccin больниц лікарн hospital =питание =питания харчуван nutrition диет дієт ~diet массаж масаж осанк постав похуд схуд ~спина ~спину ~спины ~спині гормон hormon \
     стоматолог =зуб =зубы =зубов =зуби =зубів аптек калори калорі простуд застуд",
    // fashion and beauty
    "=мода =моде =моду =моді !fashion !модн !стилист !стиліст !stylist !макияж !макіяж !makeup !маникюр !манікюр !manicure !косметик !cosmetic !beauty !skincare одежд одяг outfit clothes платье платья сукн ~dress обув взутт ~shoes туфл \
     кроссовк кросівк sneaker сумочк причёск прическ зачіск hairstyle волос ~hair =помада =помаду lipstick ресниц =вії бров ногт ногот нігт ~nails парфюм парфум perfume юбк спідниц гардероб wardrobe подиум подіум",
    // education
    "!образован !освіт !education !учёб !учеб !навчан ~урок ~уроки ~урока ~уроків ~lesson ~lessons !универ !універ !universit школ school студент student =учитель =учителя вчител teacher экзамен іспит екзамен =exam =exams =егэ =огэ =зно =нмт \
     математик math грамматик граматик grammar английск англійськ =english vocabulary ~курс ~курсы ~курси лекци лекці lecture репетитор диплом ~задачу ~задача ~задачі завдан homework выучит вивчит ~learn ~learning ~study обучен",
    // books
    "!книг !книж ~book ~books !литератур !літератур !literature !писател !письменник !поэт !поет !поэзи !поезі !poetry ~роман ~романа ~романы ~романі чита чтени ~read ~reading ~reader novel ~стих ~стихи =вірш ~вірші poem библиотек бібліотек \
     library издательств видавництв цитат quote bestseller бестселлер бестселер",
    // psychology and relationships
    "!психолог !psycholog !саморазвит !саморозвит отношени =стосунки =стосунків =стосунках relationship тревог тревож тривог тривож anxiety депресс депресі depress эмоци емоці emotion самооценк самооцінк self-esteem \
     токсичн toxic выгоран вигоран burnout привычк звичк habit психотерап therap осознанн усвідомлен mindful медитац meditat стресс ~стрес ~стресу stress счасть счастл ~щастя щаслив чувств почутт",
    // history
    "!историк !историческ !історик !історичн !historical ~history !археолог !archaeolog !древн =давній =давньої =давнього истори історі импери імпері empire ~царь ~царя ~цар король короля столети століт =century средневеков середньовіч medieval \
     революци революці revolution артефакт раскопк розкопк династи dynasty фараон pharaoh викинг вікінг viking козак казак летопис літопис =ссср =срср =ussr ancient римск римськ",
    // family and children
    "!родител !батьків !батьки !parent !малыш !малюк =baby =babies !беременн !вагітн !pregnan !младен !немовл ~мама ~мамы ~маме ~мами ~мамі ~mom ~mum ребен ребён дитин =дитячий =дети =детей =детям =детьми =діти =дітей =дітям child ~kid ~kids \
     ~сын ~сына ~дочь ~дочка ~дочку ~донька ~син ~сина toddler ~семья ~семье ~семью ~семьи ~сім'я ~сім'ї ~family воспитан вихован детсад садочок подгузник підгуз игрушк іграшк свадьб весілл wedding",
    // nature
    "!природ !nature ~лес ~леса ~лесу ~ліс ~лісу =лісі forest =цветы =цветов =цветок =цветут квіт flower растени рослин plant гриб mushroom океан ocean ~река ~реки ~реке річк ~river шторм storm ураган hurricane торнадо tornado гроза грозы \
     ~снег ~снега ~сніг ~snow ~сад ~саду ~garden огород грядк рассад розсад урожай врожай климат клімат climate эколог еколог ecolog заповедник заповідник вулкан volcano лавин",
    // anime
    "!аниме !аніме !anime =манга =манги =мангу =манґа !manga !отаку !otaku !косплей !cosplay !наруто !naruto !ghibli !гибли !гіблі сёнен сьонен shonen вайфу waifu опенинг",
    // celebrities
    "!знаменитост !знаменитіст !celebrit !шоубиз !шоубіз !папарац !paparazzi !сплетн !плітк !gossip блогер blogger influencer тиктокер tiktoker скандал scandal интервью інтерв'ю interview телеведущ телеведуч kardashian ~шоу ~show \
     поклонник фанат фанати ~fans",
    // home
    "!интерьер !інтер'єр !interior !мебел !мебл !furniture !недвижимост !нерухом квартир apartment спальн bedroom гостиная гостиную гостиной вітальн диван sofa couch ~шкаф ~шкафа ~шафа ~шафу декор decor =уют =уюта уютн затишн затишок cozy \
     =обои шпалер планировк плануван =ванная =ванную =ванной bathroom штор занавеск новостройк новобудов ikea икеа",
    // dancing
    "!танц !танец !танок !dance !dancing !dancer !хореограф !choreo !балет !ballet хип-хоп hip-hop сальса сальсу salsa =танго =tango =вальс waltz twerk тверк =шафл =shuffle брейкданс breakdance",
    // artificial intelligence
    "!нейросет !нейромереж !chatgpt !openai !midjourney =ии =ші =ai =gpt =llm =llms =claude =gemini =grok =copilot алгоритм algorithm промпт prompt чатбот чат-бот chatbot ~бот ~боты deepfake дипфейк діпфейк нейрон neural =искусственный =искусственного \
     =штучний =штучного интеллект інтелект intelligence",
    // biotechnology
    "!биотех !біотех !biotech !генетик !genetic !геном !genom !crispr !neuralink =днк =dna =рнк =rna ~ген ~гены ~генов ~гени ~генів =gene =genes клетк клеток клітин ~cell ~cells стволов стовбуров бактери бактері bacteri микроб мікроб microb белк білк protein \
     лаборатор laborator имплант імплант implant протез prosthe долголет довголіт longevity старени старінн фармацевт pharma клонир клонуван",
    // inspiration
    "!вдохнов !натхн !inspir !мотивац !мотивую !motivat мечт =мрія =мрії =мрію dream успех успеш успіх успіш success ~цель ~цели ~цілі ~goals сдавай здавай верь ~верить ~вірити believe дисциплин discipline силь ~сила ~сили strength преодол подола упорств наполеглив",
    // programming
    "!программист !програміст !programmer !coding !javascript !python !kotlin !typescript !github !devops !frontend !backend !фронтенд !бэкенд !бекенд разработчик розробник developer код кода коду =code алгоритм algorithm верстк \
     компилятор debug баги =баг framework фреймворк database sql linux docker api хакатон hackathon ",
    // space
    "!космос !космич !косміч !астроном !astronom !nasa !spacex !телескоп !telescope !космонавт !астронавт !astronaut !mars =марс =марса =марсі планет галакт ракет planet galaxy rocket орбит орбіт orbit метеор комет comet затмен затемн \
     eclipse луна =луны =місяць спутник супутник satellite starship вселенн всесвіт universe =space",
    // football
    "!футбол !football !soccer !fifa !uefa !уефа !фифа !фіфа =гол =голы =голов =гола =голи =голів =goal =goals вратар воротар пенальти пенальті penalty полузащит півзахис нападающ нападник striker goalkeeper лига ліга league =реал барселон barcelona \
     ronaldo роналду месси мессі messi арсенал arsenal ливерпул ліверпул liverpool дерби дербі derby",
    // fitness
    "!fitness !фитнес !фітнес !workout !бодибилд !бодібілд !bodybuild !йог !yoga !кроссфит !кросфіт !crossfit !пилатес !пілатес тренировк тренуван =gym упражнен вправ exercise =пресс штанг присед присід squat мышц м'яз muscle растяжк розтяжк stretch \
     похуд схуд протеин протеїн отжиман віджиман бицепс біцепс",
    // photography
    "!фотограф !photograph !фотосес !photoshoot !фотоаппарат !фотоапарат !lightroom !фотошоп !photoshop объектив об'єктив =lens кадр кадра снимок снимк знімок знімк портрет portrait экспозиц експозиц canon nikon sony плёнк ретуш retouch композиц",
    // architecture
    "!архитект !архітект !architect !небоскреб !небоскрёб !хмарочос !skyscraper здани будівл building фасад facade собор cathedral урбанист урбаніст urban замок замк castle реставрац реконструкц чертеж чертёж проект моста brutalis баухаус bauhaus",
    // beauty
    "!макияж !макіяж !makeup !маникюр !манікюр !manicure !косметик !cosmetic !beauty !skincare !beautician !визаж !візаж причёск прическ зачіск hairstyle помад lipstick ресниц =вії бров ногт нігт ~nails парфюм парфум perfume крем сыворотк сироватк serum волос",
    // garden
    "!садовод !садівни !огород !gardening !дачник !дачни !рассад !розсад !теплиц !greenhouse =дача =дачу =даче =дачі ~garden =сад =саду грядк урожай врожай семена насінн seeds помидор помідор томат огурц огірк роз розы троянд удобрен добрив \
     саженц саджанц газон lawn клумб",
    // motorcycles
    "!мотоцикл !motorcycle !motorbike !мотокросс !мотокрос !motocross !motogp !байкер !biker =мото =moto =байк =байки =байка =bike скутер scooter harley ducati kawasaki yamaha ktm эндуро ендуро enduro шлем шолом",
    // planes, trains and ships
    "!авиац !авіац !aviation !самолёт !самолет !літак !aircraft !airplane !вертолёт !вертолет !гелікоптер !helicopter !поезд !потяг !локомотив !locomotive !railway =метро metro аэропорт аеропорт airport пилот пілот pilot boeing боинг боїнг airbus \
     посадк посадка взлёт взлет зліт кабин cockpit корабл ship судн теплоход трамва tram троллейбус тролейбус железнодорож залізни",
    // weather
    "!погод !weather !ураган !hurricane !торнадо !tornado !синоптик !meteorolog !метеоролог !наводнен !повін !flood ливен злив гроз thunder шторм storm снегопад снігопад snowfall град метель хуртовин blizzard жара спека heatwave мороз \
     похолодан потеплен туман прогноз forecast",
    // law and rights
    "!юрист !адвокат !lawyer !attorney !юридич !правозахис !правозащит =суд =суда =суде =суді =судом court суддя судья judge иск =иски позов lawsuit статья стаття =ук кодекс нотариус нотаріус договор договір contract штраф =права =прав закон law legal",
    // jobs and careers
    "!вакансі !ваканси !резюме !resume !собеседован !співбесід !фриланс !фріланс !freelanc !рекрут !recruit !hiring карьер кар'єр career зарплат salary =работа =работу =робота =роботу jobs =job офис офіс office удалённ удаленн віддален remote начальник \
     коллег колег стажиров стажуван internship работодател роботодав employer",
    // shopping
    "!распаковк !розпаковк !unboxing !aliexpress !алиэкспресс !аліекспрес !wildberries !вайлдберриз !ozon !озон !amazon !rozetka !шопинг !шопінг !shopping !haul находк знахідк finds товар product магазин store маркетплейс marketplace покупк купівл \
     посылк посилк отзыв відгук review распродаж розпродаж ~sale обзор огляд",
    // languages
    "!английск !англійськ !немецк !німецьк !испанск !іспанськ !французск !французьк !китайск !китайськ !полиглот !поліглот !polyglot !ielts !toefl !vocabulary =english =deutsch =español =français произношен вимов pronunciation грамматик граматик grammar \
     перевод переклад слова слово =words =word акцент accent идиом ідіом idiom phrasal",
    // theatre
    "!театр !theatre !theater !спектакл !вистав !опера !оперн !opera !мюзикл !мюзікл !musical !broadway !бродве сцен stage премьер прем'єр актёр актер актор режиссёр режиссер режисер пьеса п'єса антракт балет ballet аплодисмент оплески",
    // comics and drawn films
    "!комикс !комікс !comics !мультфильм !мультфільм !мультик !cartoon !анимац !анімац !animation !pixar !disney !дисней !дісней !marvel !марвел !dreamworks superhero супергеро =dc batman бэтмен бетмен spiderman шрек shrek мульт персонаж",
    // calming and satisfying
    "!asmr !асмр !satisfying !relaxing !релакс !антистресс !антистрес !слайм !slime !залипательн !заспокійлив успокаивающ расслаб розслаб =relax =calm шум дожд потріскуван треск мыла мила soap hydraulic гидравличес кинетическ",
    // fishing and hunting
    "!рыбал !риболов !рибал !рыбак !fishing !fisherman !охотник !мисливе !hunting =охота =охоту =полювання щук карп карась окун pike carp bass trout форел клёв клев =крючок спиннинг спінінг удочк вудк наживк приманк =lure лодк човен улов =catch",
    // extreme sports
    "!паркур !parkour !скейт !skate !сноуборд !snowboard !сёрф !серф !surf !параплан !paraglid !парашют !parachute !skydiv !бейсджамп !wingsuit !bungee !extreme !экстрем !екстрем !bmx !альпинизм !альпінізм !скалолаз !climbing каскадёр каскадер stunt трюк трюки \
     freestyle фристайл фрістайл горнолыж гірськолиж скайдайв ролик rollerblad",
    // marketing
    "!маркетинг !marketing !smm !таргет !target !реклам !advertis !бренд !brand !seo !копирайт !копірайт !copywrit креатив creative контент content аудитор audience воронк лийк funnel трафик трафік traffic продвижен просуван promotion охват охоплен конверс convers",
    // mysteries and crimes
    "!мистик !містик !mystery !mysterious !паранормал !paranormal !привиден !привид !ghost !нло !ufo !детектив !detective !маньяк !маніяк !serial-killer !truecrime !преступлен !злочин !crime загадк загадоч загадков тайна тайны таємниц расследован розслідуван \
     исчезновен зникнен =жуткий жутк моторошн creepy scary страшн убийств вбивств murder легенд",
    // made by hand
    "!рукодел !рукоділ !handmade !hand-made !вязан !в'язан !crochet !knitting !вышив !вишив !embroider !бисер !бісер !оригам !origami !керамик !кераміка !pottery !гончар !шитьё !шитье !шиття !sewing !эпоксид !епоксид !resin !макраме крючк спиц спиц нитк пряж yarn \
     своимирук своїмирук глин clay мыловар миловар свеч свічк candle выкройк викрійк декупаж столяр резьб різьб woodwork",
    // talks and interviews
    "!подкаст !podcast !интервью !інтерв'ю !interview !ted-talk !tedx !монолог !monologue !дебат !debate !ток-шоу беседа беседу розмова розмову conversation гость гостя гості guest ведущ ведуч =host выпуск випуск episode разговор студи мнени думк opinion",
    // anything else; no words lead here, people choose it for a channel themselves
    "",
];

/// The wider topic that a narrow one belongs to: a post about football is about sport as well.
/// The topics that came later live beside the first ones and take no words away from them.
const FIRST_NARROW: usize = 32;

const WIDER: &[(usize, usize)] = &[
    (32, 2), (33, 3), (34, 7), (35, 7), (36, 11), (37, 11), (38, 18), (39, 24), (40, 12), (44, 15), (46, 19), (50, 24), (51, 7), (52, 15), (54, 13),
];

fn wider(topic: usize) -> Option<usize> {
    WIDER.iter().find(|w| w.0 == topic).map(|w| w.1)
}

fn related(a: usize, b: usize) -> bool {
    a == b || wider(a) == Some(b) || wider(b) == Some(a) || wider(a).is_some() && wider(a) == wider(b)
}


/// Common in advertisements, and nothing out of place in a post about money.
const MONEY: &str = "инвестиц інвестиц крипт crypto кредит доход дохід прибыл прибут трейдинг трейдінг trading";

const ADS: &str = "казино casino ставк букмекер bookmaker 1xbet 1win промокод промокоду заработ заробіт заробіток інвестиц airdrop пассивн пасивн займ позик onlyfans эскорт ескорт \
     скидк знижк купит купляйт заказат замовля giveaway розыгрыш розіграш гарантирован forex signals сигнал выигр выплат виплат";

struct Lexicon {
    /// Beginnings by their first letter: the beginning, the topic, the weight, whether it must be the whole word.
    starts: HashMap<char, Vec<(&'static str, usize, f32, bool)>>,
    ads: Vec<&'static str>,
    money: Vec<&'static str>,
}

fn lexicon() -> &'static Lexicon {
    static ALL: OnceLock<Lexicon> = OnceLock::new();
    ALL.get_or_init(|| {
        let mut starts: HashMap<char, Vec<_>> = HashMap::new();
        for (topic, words) in TOPICS.iter().enumerate() {
            for word in words.split_whitespace() {
                let (text, weight, whole) = match word.as_bytes()[0] {
                    b'!' => (&word[1..], 2.2, false),
                    b'=' => (&word[1..], 1.6, true),
                    b'~' => (&word[1..], 1., true),
                    _ => (word, 1., word.chars().count() <= 3),
                };
                starts.entry(text.chars().next().unwrap()).or_default().push((text, topic, weight, whole));
            }
        }
        Lexicon { starts, ads: ADS.split_whitespace().collect(), money: MONEY.split_whitespace().collect() }
    })
}

/// The topics of one word and how much it says about each.
fn word_topics(word: &str) -> Vec<(usize, f32)> {
    let Some(all) = word.chars().next().and_then(|first| lexicon().starts.get(&first)) else { return vec![] };
    let fits = || all.iter().filter(|(start, _, _, whole)| if *whole { word == *start } else { word.starts_with(start) });
    let mut found: Vec<(usize, f32)> = vec![];
    let mut add = |topic: usize, weight: f32| match found.iter_mut().find(|f| f.0 == topic) {
        Some(old) => old.1 = old.1.max(weight),
        None => found.push((topic, weight)),
    };
    // the longest beginning knows best: among the wide topics and, apart from them, among the narrow ones
    for narrow in [false, true] {
        let of_kind = || fits().filter(|(_, topic, ..)| (*topic >= FIRST_NARROW) == narrow);
        let Some(longest) = of_kind().map(|(start, ..)| start.len()).max() else { continue };
        for (_, topic, weight, _) in of_kind().filter(|(start, ..)| start.len() == longest) {
            add(*topic, *weight);
            if let Some(wide) = wider(*topic) { add(wide, *weight) }
        }
    }
    found
}

/// How many topics one post may have.
pub const MOST_TOPICS: usize = 3;

/// Every topic of a post with its share, the main one first; empty when its words do not tell. `None` is an advertisement.
pub fn about(text: &str, title: &str) -> Option<Vec<(i32, f32)>> {
    let first = classify(text, title);
    if first == SPAM { return None }
    let (scores, ..) = count(text, title);
    let best = scores.iter().copied().fold(0., f32::max);
    let mut all: Vec<(usize, f32)> = scores.iter().copied().enumerate().filter(|(i, score)| {
        // two topics that are equally strong are both right, but a word in passing makes none
        *i as i32 == first || *score >= if first == NONE { 2.2 } else { 1.6 } && *score >= 0.45 * best
    }).collect();
    all.sort_by(|a, b| (b.0 as i32 == first).cmp(&(a.0 as i32 == first)).then(b.1.total_cmp(&a.1)).then(a.0.cmp(&b.0)));
    all.truncate(MOST_TOPICS);
    let sum: f32 = all.iter().map(|a| a.1).sum();
    Some(all.into_iter().map(|(topic, score)| (topic as i32, score / sum)).collect())
}

/// What a channel is about by its name, by what it says of itself and by its last posts: the topics with their shares, the
/// main one first. A channel that writes about cooking and journeys gets both. The second number says how sure it is.
pub fn channel(title: &str, description: &str, posts: &[String]) -> (Vec<(i32, f32)>, f32) {
    let mut votes = [0f32; TOPICS.len()];
    // the name is worth three posts and the description two: they are written with care
    let mut told = 0f32;
    for (text, weight) in [(title, 3f32), (description, 2.)].into_iter().chain(posts.iter().map(|p| (p.as_str(), 1f32))) {
        let Some(all) = about(text, "") else { continue };
        if !all.is_empty() { told += weight }
        for (topic, share) in all { votes[topic as usize] += weight * share }
    }
    let sum: f32 = votes.iter().sum();
    if sum <= 0. { return (vec![], 0.) }
    let best = votes.iter().copied().fold(0., f32::max);
    let mut all: Vec<(usize, f32)> = votes.iter().copied().enumerate()// one post in passing makes no topic when there are others to tell by
        .filter(|(_, v)| *v >= if told > 5. { 1.4 } else { 0.9 } && *v >= 0.22 * best && *v >= 0.08 * sum).collect();
    // a wide topic next to its narrow one says nothing new unless there is much more of it
    let kept = all.clone();
    all.retain(|(topic, votes)| !kept.iter().any(|(other, more)| wider(*other) == Some(*topic) && *votes < 1.6 * more));
    all.sort_by(|a, b| b.1.total_cmp(&a.1).then(a.0.cmp(&b.0)));
    all.truncate(5);
    let kept: f32 = all.iter().map(|a| a.1).sum();
    let sure = (told / (told + 4.)) * (kept / sum);
    (all.into_iter().map(|(topic, votes)| (topic as i32, votes / kept)).collect(), sure)
}

/// The topic of a post, [NONE] when its words do not tell, or [SPAM].
pub fn classify(text: &str, title: &str) -> i32 {
    judge(text, title, false)
}

/// The topic by what is said in a video. People touch on many things when they talk: more words are needed than in a post,
/// and a few words about buying do not make it an advertisement.
pub fn by_speech(text: &str) -> i32 {
    judge(text, "", true)
}

/// The scores of the topics, those that have been met as a tag, and the words of advertisements in the text and in all of it.
fn count(text: &str, title: &str) -> ([f32; TOPICS.len()], [bool; TOPICS.len()], i32) {
    let mut scores = [0f32; TOPICS.len()];
    let mut tags = [false; TOPICS.len()];
    // three words of advertisements are enough, or two of them and one about money
    let mut ads = 0;
    let mut seen: Vec<String> = vec![];
    let mut add = |source: &str, factor: f32, ads: &mut i32, tags: &mut [bool; TOPICS.len()]| {
        let lower = source.chars().take(2000).collect::<String>().to_lowercase();
        for raw in lower.split_whitespace() {
            if raw.contains("://") || raw.starts_with('@') || raw.contains("t.me/") { continue }
            for piece in raw.split(|c: char| !(c.is_alphanumeric() || matches!(c, '#' | '_' | '\'' | '’'))) {
                let tag = piece.starts_with('#');
                let word = piece.trim_matches(|c| c == '#' || c == '_' || c == '\'').replace('’', "'");
                // the same word again adds nothing
                if word.chars().count() < 2 || seen.contains(&word) { continue }
                if lexicon().ads.iter().any(|ad| word.starts_with(ad)) { *ads += 20 } else if lexicon().money.iter().any(|ad| word.starts_with(ad)) { *ads += 1 }
                for (topic, weight) in word_topics(&word) {
                    scores[topic] += weight * factor * if tag { 1.3 } else { 1. };
                    if tag { tags[topic] = true }
                }
                seen.push(word);
            }
        }
    };
    add(text, 1., &mut ads, &mut tags);
    let ads_in_text = ads;
    add(title, 1.2, &mut ads, &mut tags);
    (scores, tags, ads_in_text)
}

fn judge(text: &str, title: &str, speech: bool) -> i32 {
    let (scores, tags, ads) = count(text, title);
    // a tag of a narrow topic is the same tag as that of the wide one
    if !speech && ads > 40 || tags.iter().enumerate().filter(|(i, t)| **t && *i < FIRST_NARROW).count() >= 5 {
        return SPAM;
    }
    let top = |fits: &dyn Fn(usize) -> bool| (0..scores.len()).filter(|i| fits(*i)).max_by(|a, b| scores[*a].total_cmp(&scores[*b]));
    let least = if speech { 2.6 } else { 1.6 };
    let ahead = if speech { 1.4 } else { 1.25 };
    // the first topics decide among themselves; a later one is asked when none of them is sure, or when it says it closer
    let wide = top(&|i| i < FIRST_NARROW).unwrap();
    let second = (0..FIRST_NARROW).filter(|i| *i != wide).map(|i| scores[i]).fold(0., f32::max);
    let sure = scores[wide] >= least && scores[wide] >= second * ahead;
    let narrow = top(&|i| i >= FIRST_NARROW).unwrap();
    let rival = (FIRST_NARROW..scores.len()).filter(|i| *i != narrow).map(|i| scores[i]).fold(0., f32::max);
    if scores[narrow] >= least.max(2.) && scores[narrow] >= rival * 1.1 {
        let closer = sure && wider(narrow) == Some(wide) && scores[narrow] >= 0.6 * scores[wide];
        let alone = !sure && scores[narrow] >= 1.25 * (0..FIRST_NARROW).filter(|i| !related(*i, narrow)).map(|i| scores[i]).fold(0., f32::max);
        let stronger = sure && wider(narrow).is_none() && scores[narrow] >= 1.5 * scores[wide];
        if closer || alone || stronger { return narrow as i32 }
    }
    if sure { wide as i32 } else { NONE }
}

/// What the recogniser of pictures calls the things that tell the topic, with how much they tell.
const SEEN: &[(i32, f32, &str)] = &[
    (0, 1., "news|newspaper"),
    (1, 0.8, "clown|comics"),
    (2, 0.8, "computer|mobile phone|gadget|software|laptop|electronic device"),
    (3, 1., "nebula|space|comet|rocket|moon|dinosaur|spacecraft|planet|galaxy|telescope|volcano|star"),
    (24, 0.8, "flora|flower|petal|plant|forest|jungle|reef|icicle|twig|garden|tree|bonsai|mushroom|bouquet"),
    (4, 0.9, "video game|games|gamepad|lego"),
    (6, 1., "concert|musical instrument|piano|guitar|deejay|singer|pop music|musical|musician|violin|drum"),
    (7, 1., "soccer|stadium|sports|badminton|gymnastics|basketball|football|volleyball|rugby|tennis|skiing|snowboarding|surfing|skateboarder|curling|windsurfing|boxer|running|swimming|wakeboarding|track|ice hockey|martial arts"),
    (7, 0.6, "muscle|jersey|competition|cycling|pitch|team|goggles"),
    (8, 1., "vacation|beach|mountain|cliff|waterfall|island|camping|backpacking|canyon|glacier|iceberg|lighthouse|dune|rafting|safari|sunset|desert"),
    (8, 0.6, "lake|river|pier|boat|bridge|skyline|tower|palace|ruins|monument|cave|airplane|sailboat|kayak|sky|picnic|rock"),
    (9, 1., "food|cuisine|pizza|fast food|hot dog|cheeseburger|cookie|cake|gelato|icing|fruit|vegetable|couscous|pho|pasteles|bento|supper|dessert|bread|sushi|juice|coffee|lobster|meal|cookware and bakeware"),
    (9, 0.6, "tableware|cutlery|eating|menu|cola|saucer|sink"),
    (10, 1., "cat|dog|bird|pet|bear|horse|himalayan|shetland sheepdog|gerbil|dalmatian|cairn terrier|cavalier|ragdoll|pixie-bob|cattle|herd|insect|butterfly|penguin|waterfowl|duck|turtle|aquarium|pomacentridae|fish|sphynx|bullfighting|dog breed"),
    (11, 1., "watercolor paint|statue|porcelain|painting|sketch|drawing|sculpture|poster"),
    (12, 1., "car|vehicle|bumper|windshield|wheel|motorcycle|speedometer|racing|tire|van|truck|tractor|race car"),
    (13, 1., "crochet|knitting|wheelbarrow|construction|tool|sewing|carpentry"),
    (15, 1., "money|cash|coin"),
    (18, 1., "lipstick|makeup|dress|fashion|jewellery|necklace|bracelet|eyelash|shoe|handbag|high heels|nail|gown"),
    (19, 1., "blackboard|classroom|graduation|school|whiteboard"),
    (20, 1., "book|library|bookcase"),
    (23, 0.9, "baby|toddler|child|bride"),
    (25, 0.9, "cartoon|anime"),
    (27, 0.9, "couch|furniture|curtain|cabinetry|bathroom|bedroom|living room|interior design|shelving"),
    (27, 0.5, "room|chair|cushion|bed|pillow|desk"),
    (28, 1., "dance|ballet|ballroom|tango|dancer"),
];

/// The topic by what is on the picture; `sure` is how sure the recogniser is of every name.
pub fn by_picture(names: &[String], sure: &[f32]) -> i32 {
    let mut scores = [0f32; TOPICS.len()];
    for (name, sure) in names.iter().zip(sure) {
        let name = name.to_lowercase();
        for (topic, weight, all) in SEEN {
            if all.split('|').any(|one| one == name) { scores[*topic as usize] += weight * sure }
        }
    }
    let best = (0..scores.len()).max_by(|a, b| scores[*a].total_cmp(&scores[*b])).unwrap();
    let second = (0..scores.len()).filter(|i| *i != best).map(|i| scores[i]).fold(0., f32::max);
    if scores[best] >= 0.72 && scores[best] >= second * 1.4 { best as i32 } else { NONE }
}

#[cfg(test)]
mod tests {
    use super::*;

    const NEWS: i32 = 0; const HUMOR: i32 = 1; const TECH: i32 = 2; const SCIENCE: i32 = 3; const GAMES: i32 = 4; const MOVIES: i32 = 5; const MUSIC: i32 = 6;
    const SPORT: i32 = 7; const TRAVEL: i32 = 8; const FOOD: i32 = 9; const ANIMALS: i32 = 10; const ART: i32 = 11; const CARS: i32 = 12; const DIY: i32 = 13;

    const POLITICS: i32 = 14; const BUSINESS: i32 = 15; const CRYPTO: i32 = 16; const HEALTH: i32 = 17; const FASHION: i32 = 18; const EDUCATION: i32 = 19;
    const BOOKS: i32 = 20; const PSYCHOLOGY: i32 = 21; const HISTORY: i32 = 22; const FAMILY: i32 = 23; const NATURE: i32 = 24; const ANIME: i32 = 25;
    const STARS: i32 = 26; const HOME: i32 = 27; const DANCE: i32 = 28; const AI: i32 = 29; const BIOTECH: i32 = 30; const INSPIRATION: i32 = 31;

    /// A narrower topic is as good.
    fn right(got: i32, wanted: i32) -> bool {
        got == wanted || got >= 0 && wanted >= 0 && wider(got as usize) == Some(wanted as usize)
    }

    const POSTS: &[(i32, &str, &str)] = &[
        (POLITICS, "Президент подписал закон о бюджете. Парламент поддержал его вчера вечером", "Главное за день"),
        (NEWS, "⚡️ В центре города крупный пожар, полиция перекрыла улицу", "Срочно"),
        (NEWS, "Уряд повідомив про нові правила з 1 січня", "Новини України"),
        (NEWS, "BREAKING: officials say the election results will be announced tonight", "World"),
        (HUMOR, "Когда сказал «буду через 5 минут» 😂 жиза", "Мемы на каждый день"),
        (HUMOR, "Лучший анекдот этой недели, ржу второй день", ""),
        (HUMOR, "This is hilarious, wait for the end lol", "Daily memes"),
        (HUMOR, "Смішно аж до сліз 😂 #гумор", ""),
        (TECH, "Новый айфон разобрали: внутри другой процессор и батарея больше", "Гаджеты"),
        (AI, "Нейросеть научилась писать код лучше разработчиков", ""),
        (TECH, "Google випустила оновлення для Android, що змінилося в застосунку камери", ""),
        (TECH, "This robot folds laundry faster than you #ai", "Future tech"),
        (SCIENCE, "Учёные нашли планету, похожую на Землю, в соседней галактике", ""),
        (SCIENCE, "Телескоп показал, как выглядит рождение звезды", "Космос сегодня"),
        (NATURE, "Вулкан проснувся після ста років сну. Природа вражає", ""),
        (SCIENCE, "NASA just released new footage from Mars", ""),
        (GAMES, "Прошёл финального босса без урона, 40 часов попыток", "Геймерский уголок"),
        (GAMES, "Новый режим в Dota 2 уже доступен", ""),
        (GAMES, "Building a whole city in Minecraft in 100 days", ""),
        (GAMES, "Стрім о 20:00, граємо в нову гру на PS5", ""),
        (MOVIES, "Вышел трейлер второго сезона, премьера в марте", "Сериалы"),
        (MOVIES, "Этот актёр сыграл сразу три роли в одном фильме", ""),
        (MOVIES, "Best scene of the movie, change my mind", ""),
        (MOVIES, "Режисер розповів, як знімали фінал серіалу", ""),
        (MUSIC, "Сыграл любимую песню на гитаре одной рукой", ""),
        (MUSIC, "Как звучал этот концерт с первого ряда 🔥", ""),
        (MUSIC, "She sang this song live and the band went silent", "Music room"),
        (MUSIC, "Новий альбом гурту вже на Spotify", ""),
        (SPORT, "Гол на 90-й минуте! Матч закончился 3:2", ""),
        (SPORT, "Тренировка на пресс дома: 5 упражнений", "Фитнес с Аней"),
        (SPORT, "Unbelievable goal in the last second of the match", ""),
        (SPORT, "Чемпіон світу з боксу повернувся на ринг", ""),
        (TRAVEL, "Утро в горах, подъём занял шесть часов. Маршрут в комментариях", ""),
        (TRAVEL, "Самый красивый пляж Турции, куда не возят туристов", ""),
        (TRAVEL, "Three days on this island changed me. Hiking and sunsets", ""),
        (TRAVEL, "Подорож Карпатами: водоспад, про який мало хто знає", ""),
        (FOOD, "Рецепт сырников без муки за 10 минут", ""),
        (FOOD, "Готовим ужин из трёх продуктов: курица, соус и паста", "Кухня без правил"),
        (FOOD, "The best pizza dough you will ever make", "Cooking"),
        (FOOD, "Смачний борщ, як у бабусі", ""),
        (ANIMALS, "Кот не пускает хозяина на диван", ""),
        (ANIMALS, "Щенок впервые увидел снег 🐶", ""),
        (ANIMALS, "This dog waits for the mailman every day", "Cute animals"),
        (ANIMALS, "Панда вирішила, що сьогодні ніхто не працює", "Тварини"),
        (ART, "Рисую портрет акварелью за час", ""),
        (ART, "Как выстроить композицию кадра: три приёма для фотографа", ""),
        (ART, "Turning an old wall into a painting", "Street art"),
        (ART, "Виставка молодих художників у музеї", ""),
        (CARS, "Разгон до сотни за 2,9 секунды. Двигатель V8", ""),
        (CARS, "BMW 1995 года после полного восстановления кузова", ""),
        (CARS, "Listen to this engine 😍", "Racing cars"),
        (CARS, "Перший тест електромобіля взимку: скільки проїде на одній зарядці", ""),
        (DIY, "Лайфхак: как почистить духовку без химии", "Советы на каждый день"),
        (DIY, "Сделали полку из старых досок, инструкция внутри", "Своими руками"),
        (DIY, "5 cleaning tips that actually work", "Life guide"),
        (DIY, "Поради для дому: як прибрати пляму з килима", ""),
        // somebody else's tag does not outweigh what is written
        (SPORT, "Матч дня: вратарь отбил пенальти, команда вышла в финал лиги #котики", "Футбол"),
        // nothing to tell by, and that is said
        (NONE, "Доброе утро всем ☀️", ""),
        (NONE, "Смотрите до конца", "Интересное"),
        (NONE, "", ""),
        (NONE, "Который час? Которая из них лучше?", ""),
        // advertisements
        (SPAM, "Заработок от 500$ в день! Казино дарит промокод, выплаты сразу", ""),
        (SPAM, "Смотри #мемы #кино #спорт #игры #музыка #авто #рецепты", ""),
        (SPAM, "Crypto airdrop: guaranteed trading signals, giveaway inside", ""),
    ];

    #[test]
    fn tells_what_a_post_is_about() {
        let wrong: Vec<_> = POSTS.iter().map(|p| (classify(p.1, p.2), p)).filter(|(got, p)| !right(*got, p.0)).collect();
        for (got, p) in &wrong { println!("{got} instead of {}: {} | {}", p.0, p.1, p.2) }
        println!("{} of {} right", POSTS.len() - wrong.len(), POSTS.len());
        assert!(wrong.len() * 20 <= POSTS.len(), "{} wrong", wrong.len());
    }

    #[test]
    fn tells_by_the_speech() {
        for (topic, text) in [
            (FOOD, "Сегодня готовим простой ужин. Берём курицу, добавляем соус, сыр и немного масла. Запекаем в духовке сорок минут"),
            (ANIMALS, "посмотрите на этого кота моя собака увидела котёнка первый раз и не знает что делать"),
            (SPORT, "Последняя минута матча, вратарь отбивает мяч, команда бежит в атаку, и это гол"),
            (NONE, "Привет всем. Сегодня просто хочу поговорить. День был долгий, я немного устала, но всё хорошо"),
            (CARS, "So this car has a new engine, four hundred horsepower, and the wheels are huge"),
            (TECH, "У цьому смартфоні новий процесор, камера стала кращою, а застосунки відкриваються миттєво"),
            // one word in passing
            (NONE, "Ну и вот, вышла я из магазина, там кот сидит, а я опаздываю на встречу"),
            (NONE, "купить можно по промокоду, скидка до конца недели, розыгрыш завтра"),
        ] {
            assert!(right(by_speech(text), topic), "{text}: {}", by_speech(text));
        }
    }

    #[test]
    fn odd_input() {
        for text in ["###", "#", "'’'", "\u{0}\u{FFFF}", "ß ﬁ İİİ", &"кот ".repeat(5000), &"#".repeat(3000), "😂😂😂"] {
            classify(text, text);
        }
        assert_eq!(classify(&"кот ".repeat(5000), ""), ANIMALS);
    }

    /// Written before the words were tried on them.
    const LATER: &[(i32, &str, &str)] = &[
        (POLITICS, "Депутаты проголосовали за законопроект во втором чтении", ""), (POLITICS, "Senate votes on the new bill tonight", ""), (POLITICS, "Міністр подав у відставку після голосування", ""),
        (BUSINESS, "Доллар вырос до максимума за год, что будет с рублём", ""), (BUSINESS, "Як відкрити бізнес з нуля: податки та перші продажі", ""), (BUSINESS, "The company reported record profit this quarter", ""),
        (CRYPTO, "Биткоин обновил максимум, эфир идёт следом", ""), (CRYPTO, "Как работает блокчейн за одну минуту", ""), (CRYPTO, "Ethereum wallet explained for beginners", ""),
        (HEALTH, "Врач рассказал, какие витамины нужны зимой", ""), (HEALTH, "Як покращити сон: поради лікаря", ""), (HEALTH, "5 symptoms you should never ignore, doctor explains", ""),
        (FASHION, "Собрала три образа с одним платьем", "Стилист"), (FASHION, "Макіяж за п'ять хвилин на щодень", ""), (FASHION, "Winter outfit ideas with these shoes", ""),
        (EDUCATION, "Разбираем задачу из ЕГЭ по математике", ""), (EDUCATION, "10 англійських слів, які варто вивчити", ""), (EDUCATION, "This teacher makes every lesson unforgettable", ""),
        (BOOKS, "Три книги, которые я перечитываю каждый год", ""), (BOOKS, "Вірш, який знає кожен", "Поезія"), (BOOKS, "What I am reading this month", "Library"),
        (PSYCHOLOGY, "Почему мы боимся отношений, отвечает психолог", ""), (PSYCHOLOGY, "Як впоратися з тривогою та вигоранням", ""), (PSYCHOLOGY, "Toxic habits that ruin your self-esteem", ""),
        (HISTORY, "Археологи нашли древний город под песком", ""), (HISTORY, "Чим жили козаки: історичні факти", ""), (HISTORY, "How the Roman empire fell, history in one minute", ""),
        (FAMILY, "Первые слова малыша, папа не сдержал слёз", ""), (FAMILY, "Як вихователька заспокоює дітей", "Батькам"), (FAMILY, "Newborn baby meets the family", ""),
        (NATURE, "Как растёт гриб, съёмка за трое суток", "Лес"), (NATURE, "Шторм на узбережжі, океан вражає", ""), (NATURE, "These flowers open only at night in the forest", ""),
        (ANIME, "Косплей на главную героиню, шили месяц", ""), (ANIME, "Найкращі аніме цього сезону", ""), (ANIME, "Every Ghibli meal in one video", "Anime"),
        (STARS, "Папарацци сняли актёра с новой девушкой", "Шоубиз"), (STARS, "Інтерв'ю з блогеркою, яке обговорюють усі", ""), (STARS, "Celebrity red carpet moments, best of the interview", ""),
        (HOME, "Как обставить маленькую квартиру: интерьер до и после", ""), (HOME, "Затишна спальня за два вихідні", ""), (HOME, "Tiny apartment tour, cozy furniture", ""),
        (DANCE, "Танец, который повторяют все", ""), (DANCE, "Балет за лаштунками: репетиція", ""), (DANCE, "Street dance battle, choreography by me", ""),
        (AI, "ИИ озвучил ролик голосом диктора", ""), (AI, "Як писати промпти для ChatGPT", ""), (AI, "OpenAI shows a new model", ""),
        (BIOTECH, "Учёные вырастили орган из стволовых клеток", ""), (BIOTECH, "CRISPR: як редагують гени", ""), (BIOTECH, "Neuralink patient plays with the implant", ""),
        (INSPIRATION, "Не сдавайся: история о мечте и успехе", ""), (INSPIRATION, "Мотивація на кожен день", ""), (INSPIRATION, "Discipline beats talent, believe in your dream", ""),
        // these words live in the new lists too and must not lead astray
        (NONE, "Семь минут, которые стоит досмотреть", ""), (NONE, "Дома лучше всего", ""), (NONE, "Это не имеет никакого отношения к делу", ""), (NONE, "Забавная история из жизни", ""),
        (NONE, "Здорово получилось, правда?", ""), (NONE, "Читайте в нашем канале", ""), (NONE, "Красивый цвет, правда?", ""), (NONE, "Образ жизни у всех разный", ""),
        (SPAM, "Крипта без риска: гарантированный пассивный доход, заработок каждый день", ""), (SPAM, "Казино онлайн, бонус по промокоду, ставки на спорт", ""),
        (BUSINESS, "Инвестиции для начинающих: доход, прибыль и кредит простыми словами", ""),
    ];

    /// Written after the words, to lead them astray.
    const HARD: &[(i32, &str, &str)] = &[
        (NONE, "Я так рада вас всех видеть!", ""), (NONE, "Не могу в это верить", ""), (NONE, "Роман сделал это снова", ""), (NONE, "Мама, я в телевизоре", ""), (NONE, "Сила привычки", ""),
        (NONE, "Вот это шоу", ""), (NONE, "Утро, снег, тишина", ""), (NONE, "Как вам такой сон?", ""), (NONE, "I can't believe this", ""), (NONE, "Wait for it", ""), (NONE, "Це треба бачити", ""),
        (NONE, "Кто узнал себя?", ""), (NONE, "Отметь друга, который так делает", ""), (NONE, "Счастливого Рождества!", ""), (NONE, "Ждём вас завтра в 18:00", ""), (NONE, "Курс молодого бойца", ""),
        (SPORT, "Роман забил три гола в одном матче", ""), (ANIMALS, "Мама-кошка учит котят охотиться", ""), (FOOD, "Семья готовит ужин: борщ по бабушкиному рецепту", ""), (MUSIC, "Песня о мечте, которую написали за ночь", ""),
        (CARS, "Новый электромобиль проехал тысячу километров", ""), (GAMES, "Эта игра научит вас стратегии", "Геймплей"), (MOVIES, "Трейлер фильма по роману Стивена Кинга", ""), (HISTORY, "Как выглядел Рим две тысячи лет назад: древний форум", ""),
        (POLITICS, "Парламент принял закон о бюджете", ""), (BUSINESS, "Центробанк изменил ставку: что будет с ипотекой и вкладами в банках", ""), (HEALTH, "Почему болит спина и какие упражнения советует врач", ""),
        (EDUCATION, "Учитель объяснил дроби за минуту", "Математика"), (BOOKS, "Писатель читает отрывок из новой книги", ""), (NATURE, "Как растут цветы, замедленная съёмка", "Природа"),
        (HOME, "Ремонт в спальне: шкаф, шторы и новый диван", ""), (DANCE, "Танцуем вместе, повторяйте", ""), (AI, "Нейросеть дорисовала картину", ""), (CRYPTO, "Что такое стейблкоин и зачем нужен кошелёк", ""),
        (PSYCHOLOGY, "Как справиться со стрессом и не выгореть", ""), (FASHION, "Что надеть зимой: стилист собирает гардероб", ""), (FAMILY, "Чем занять ребёнка в дороге: пять игрушек", "Родителям"), (BIOTECH, "Бионический протез управляется мыслями", "Биотех"),
        (INSPIRATION, "Она шла к мечте десять лет. Не сдавайтесь", "Мотивация"), (TRAVEL, "Остров, где нет машин: наш отпуск на море", ""), (SCIENCE, "Физики поймали частицу из другой галактики", ""),
        (TECH, "Обзор ноутбука, который весит меньше килограмма", ""), (NEWS, "Землетрясение у берегов Японии, есть пострадавшие", ""), (HUMOR, "Кот и пылесос, смешно до слёз, мем года", ""),
        (ANIME, "Топ-5 аниме для новичков", ""), (STARS, "Звезда сериала вышла замуж, папарацци всё сняли", ""),
    ];

    #[test]
    fn is_not_led_astray() {
        let wrong: Vec<_> = HARD.iter().map(|p| (classify(p.1, p.2), p)).filter(|(got, p)| !right(*got, p.0)).collect();
        for (got, p) in &wrong { println!("{got} instead of {}: {} | {}", p.0, p.1, p.2) }
        println!("hard: {} of {} right", HARD.len() - wrong.len(), HARD.len());
        assert!(wrong.iter().filter(|w| w.0 != NONE).count() <= 3 && wrong.len() * 6 <= HARD.len());
    }

    #[test]
    fn tells_the_later_topics() {
        let wrong: Vec<_> = LATER.iter().map(|p| (classify(p.1, p.2), p)).filter(|(got, p)| !right(*got, p.0)).collect();
        for (got, p) in &wrong { println!("{got} instead of {}: {} | {}", p.0, p.1, p.2) }
        println!("later: {} of {} right", LATER.len() - wrong.len(), LATER.len());
        // not sure is better than wrong
        assert!(wrong.iter().filter(|w| w.0 != NONE).count() <= 2 && wrong.len() * 10 <= LATER.len());
    }

    #[test]
    fn tells_the_narrow_topics() {
        let all: &[(i32, &str, &str)] = &[
            (32, "Пять ошибок в Python, которые делает каждый программист", ""), (32, "Frontend developer roadmap: learn JavaScript first", ""), (33, "SpaceX запустила ракету Starship на орбиту", ""), (33, "Астронавт показав Землю з орбіти", ""),
            (34, "Гол на 90-й минуте! Матч закончился 3:2", "Футбол"), (34, "Messi scores a penalty in the derby", ""), (35, "Тренировка на пресс дома: 5 упражнений", "Фитнес с Аней"), (36, "Как фотограф ставит свет: портрет одним объективом", ""),
            (37, "Архитектор показал фасад нового небоскрёба", ""), (38, "Макияж за пять минут: помада и ресницы", ""), (39, "Когда сеять рассаду томатов: советы дачника", ""), (40, "Байкер проехал на мотоцикле через всю страну", ""),
            (41, "Посадка Боинга глазами пилота", "Авиация"), (41, "Новий потяг вийшов на залізницю", ""), (42, "Ураган и ливень: прогноз погоды на выходные", ""), (43, "Адвокат объяснил, как подать иск в суд", ""),
            (44, "Как пройти собеседование и написать резюме", ""), (45, "Распаковка посылки с Aliexpress: пять находок", ""), (46, "Английский за минуту: произношение и идиомы", ""), (47, "Премьера спектакля в театре: кадры со сцены", ""),
            (48, "Новый мультфильм Pixar: первые кадры", ""), (49, "Satisfying slime ASMR", ""), (50, "Рыбалка на щуку: спиннинг и приманка", ""), (51, "Паркур на крышах и трюки на скейте", ""),
            (52, "Таргет и SMM: как бренду получить охваты", ""), (53, "Паранормальное: привидение попало на камеру", ""), (54, "Вязание крючком для начинающих, пряжа и нитки", ""), (55, "Новый выпуск подкаста: гость рассказал о беседе", ""),
        ];
        let wrong: Vec<_> = all.iter().filter(|p| about(p.1, p.2).is_none_or(|found| !found.iter().any(|f| f.0 == p.0))).collect();
        for p in &wrong { println!("{:?} instead of {}: {} | {}", about(p.1, p.2), p.0, p.1, p.2) }
        assert!(wrong.is_empty(), "{} wrong", wrong.len());
    }

    #[test]
    fn a_post_may_have_several_topics() {
        let names = |text: &str| about(text, "").unwrap().iter().map(|a| a.0).collect::<Vec<_>>();
        let both = names("Рецепт пиццы прямо из путешествия: кухня Италии, отель у моря и лучший пляж");
        assert!(both.contains(&FOOD) && both.contains(&TRAVEL), "{both:?}");
        assert_eq!(names("Доброе утро всем"), Vec::<i32>::new());
        assert!(about("Смотри #мемы #кино #спорт #игры #музыка #авто #рецепты", "").is_none());
        let shares = about("Рецепт сырников без муки за 10 минут", "").unwrap();
        assert!((shares.iter().map(|s| s.1).sum::<f32>() - 1.).abs() < 1e-3 && shares.len() <= MOST_TOPICS);
    }

    #[test]
    fn a_channel_may_have_several_topics() {
        let posts = |all: &[&str]| all.iter().map(|p| p.to_string()).collect::<Vec<_>>();
        let (both, sure) = channel("Лена в пути", "Рецепты и путешествия", &posts(&["Рецепт пасты за 15 минут", "Готовим ужин: курица и соус", "Лучший пляж острова", "Маршрут по горам на три дня", "Доброе утро!", "Торт без выпечки", "Отель у моря"]));
        let names: Vec<i32> = both.iter().map(|b| b.0).collect();
        assert!(names.contains(&FOOD) && names.contains(&TRAVEL), "{both:?}");
        assert!(sure > 0.5, "{sure}");
        let (one, _) = channel("Футбол сегодня", "", &posts(&["Гол на последней минуте матча", "Вратарь отбил пенальти", "Лига чемпионов: обзор матча", "Кот на поле остановил матч"]));
        assert_eq!(one[0].0, 34, "{one:?}");
        assert!(!one.iter().any(|o| o.0 == ANIMALS), "{one:?}");
        assert_eq!(channel("Привет", "", &[]), (vec![], 0.));
        // advertisements do not vote
        assert_eq!(channel("Привет", "", &posts(&["Казино онлайн, бонус по промокоду, ставки на спорт"])).0, vec![]);
    }

    const OTHERS: &[(i32, &str, &str)] = &[
        (NONE, "Автор этого видео просто гений", ""),
        (NONE, "Реально не ожидал такого, смотрите до конца", ""),
        (NONE, "Странно, но я так и не понял, чем всё закончилось", ""),
        (NONE, "Цього місяця було багато роботи", ""),
        (NONE, "Вечером расскажу, как всё прошло", ""),
        (NONE, "Лист упал на песок", ""),
        (NONE, "What a day! Thank you all", ""),
        (POLITICS, "Правительство утвердило новый бюджет, министр ответил на вопросы", ""),
        (NEWS, "Поліція встановила причину ДТП на трасі", ""),
        (NEWS, "Землетрясение магнитудой 5,8 произошло у побережья", ""),
        (HUMOR, "Мем дня", ""),
        (HUMOR, "Когда твой друг решил пошутить 😂 угар", "Приколы"),
        (TECH, "Обзор смартфона за 200 долларов: стоит ли брать", ""),
        (AI, "ChatGPT теперь умеет звонить", ""),
        (TECH, "Как ускорить старый ноутбук: меняем диск, программа для чистки", ""),
        (SCIENCE, "Почему Луна всегда повёрнута к нам одной стороной? Объясняет физик", ""),
        (SCIENCE, "Дослідники показали, як працює ДНК", "Наука простими словами"),
        (GAMES, "Собрал самый быстрый билд для рейда, стрим вечером", "Геймплей каждый день"),
        (GAMES, "GTA 6 gameplay leaked?", ""),
        (MOVIES, "Топ-5 фильмов на выходные", ""),
        (MOVIES, "Новый сериал от Netflix побил рекорд", ""),
        (MUSIC, "Кавер на пианино, наушники обязательно", ""),
        (MUSIC, "Перша пісня з нового альбому", ""),
        (SPORT, "Тренер рассказал, как команда готовилась к финалу", "Футбол сегодня"),
        (SPORT, "Leg day: 4 exercises for your workout", ""),
        (TRAVEL, "Отель за 30 евро с видом на море", ""),
        (TRAVEL, "Hidden beach in Portugal nobody talks about", ""),
        (FOOD, "Как приготовить идеальный стейк: мясо, соль, масло", ""),
        (FOOD, "Chocolate cake in 5 minutes", ""),
        (FOOD, "Готуємо вареники з картоплею, рецепт у коментарях", ""),
        (ANIMALS, "Енот стащил печенье у туристов и убежал. Животные такие", ""),
        (ANIMALS, "Котёнок и собака стали друзьями", ""),
        (ART, "Процесс рисования портрета маслом, художник работает 12 часов", ""),
        (ART, "Логотип за 10 минут в Figma", "Дизайн"),
        (CARS, "Toyota Supra на дрифте", ""),
        (CARS, "Как звучит мотор без глушителя, машина мечты", ""),
        (DIY, "Как починить кран своими руками: инструкция", "Лайфхаки для дома"),
        (DIY, "Easy DIY shelf for your kitchen", ""),
    ];

    #[test]
    fn tells_what_other_posts_are_about() {
        let wrong: Vec<_> = OTHERS.iter().map(|p| (classify(p.1, p.2), p)).filter(|(got, p)| !right(*got, p.0)).collect();
        for (got, p) in &wrong { println!("{got} instead of {}: {} | {}", p.0, p.1, p.2) }
        println!("others: {} of {} right", OTHERS.len() - wrong.len(), OTHERS.len());
        // not knowing is better than a mistake
        assert!(wrong.iter().filter(|(got, _)| *got != NONE).count() <= 2);
        assert!(wrong.len() * 8 <= OTHERS.len(), "{} wrong", wrong.len());
    }

    #[test]
    fn tells_by_the_picture() {
        let see = |all: &[(&str, f32)]| by_picture(&all.iter().map(|x| x.0.to_string()).collect::<Vec<_>>(), &all.iter().map(|x| x.1).collect::<Vec<_>>());
        assert_eq!(see(&[("Cat", 0.92), ("Pillow", 0.7)]), ANIMALS);
        assert_eq!(see(&[("Food", 0.9), ("Cuisine", 0.85), ("Tableware", 0.7)]), FOOD);
        assert_eq!(see(&[("Vehicle", 0.8), ("Wheel", 0.8), ("Sky", 0.9)]), CARS);
        assert_eq!(see(&[("Mountain", 0.8), ("Sky", 0.9), ("Lake", 0.6)]), TRAVEL);
        assert_eq!(see(&[("Hair", 0.9), ("Smile", 0.8), ("Selfie", 0.7)]), NONE);
        assert_eq!(see(&[("Dog", 0.7), ("Food", 0.7)]), NONE);
        assert_eq!(see(&[]), NONE);
        assert_eq!(see(&[("Cat", f32::NAN)]), NONE);
        // one thing that is only a guess tells nothing, two of them do
        assert_eq!(see(&[("Vehicle", 0.62)]), NONE);
        assert_eq!(see(&[("Vehicle", 0.62), ("Wheel", 0.6)]), CARS);
    }
}
