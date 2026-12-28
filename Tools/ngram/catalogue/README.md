# Открытый список каналов Ngram · Open list of channels

Ngram читает [catalogue.json](catalogue.json) не чаще раза в час и берёт отсюда каналы и слова для ленты клипов. Список люди заполняют руками: никто не собирает его программой и не копирует сюда чужие посты, подписчиков или просмотры.

**Добавить канал.** Откройте `catalogue.json`, нажмите карандаш, допишите строку в `channels` и отправьте предложение:

```json
{"name": "имя_без_собаки", "topics": ["SCIENCE"], "languages": ["ru"]}
```

- Только открытые каналы, где сами выкладывают видео.
- Не подходят: обман, чужие видео без разрешения, эротика, насилие, личные данные.
- Хозяин канала может попросить убрать его: напишите в Issues, канал уберут без вопросов.

Темы: `NEWS HUMOR TECH SCIENCE GAMES MOVIES MUSIC SPORT TRAVEL FOOD ANIMALS ART CARS DIY POLITICS BUSINESS CRYPTO HEALTH FASHION EDUCATION BOOKS PSYCHOLOGY HISTORY FAMILY NATURE ANIME STARS HOME DANCE AI BIOTECH INSPIRATION`, а с Ngram 4.3 ещё `CODE SPACE FOOTBALL FITNESS PHOTO ARCHITECTURE BEAUTY GARDEN MOTO TRANSPORT WEATHER LAW JOBS SHOPPING LANGUAGES THEATRE CARTOONS CALM FISHING EXTREME MARKETING MYSTERY CRAFTS TALKS OTHER`.

У канала может быть до пяти тем, главная пишется первой: `"topics": ["SPACE", "SCIENCE", "TECH"]`. Старые версии не знают новых тем, поэтому к узкой теме стоит добавить широкую (`FOOTBALL` и `SPORT`). `OTHER` — для того, что никуда не подходит.

`tags` — слова к темам. Они нужны, только если в настройках ленты включён поиск по тегам.

**Посоветовать каналы.** В Ngram: клипы → «Найти ещё» → «Посоветовать каналы». С версии 4.3 совет уходит автору Ngram через Telegram в зашифрованном виде, и аккаунт GitHub не нужен. Если это недоступно, приложение откроет готовый Issue, а отправите его вы сами. Issue виден всем под вашим именем на GitHub. Подписываться на канал не нужно: кнопка есть в меню поста, клипа и профиля канала. Считаются все открытые Issue человека вместе, а если канал назван несколько раз — последнее слово. Закройте Issue, и эти голоса исчезнут. Строка `+ имя ТЕМА ТЕМА ru` советует канал, `- имя` — не советует.

`feed.json` собирает `recommend.py`: раз в два часа и после каждого нового совета. Там оценки каналов и то, какие каналы советуют вместе. Имён людей в файле нет. Канал, которого нет в `catalogue.json`, появляется, когда его посоветуют двое или хозяин проекта. Остальные лежат в `waiting` и ждут решения. Править `feed.json` руками бесполезно.

- `collections` — подборки каналов; `until` — до какого дня показывать.
- `packs` — готовые фильтры: слова, посты с которыми человек может скрыть одним переключателем.
- `blocked` — каналы, которые не попадут в рекомендации.
- `recipe` — поправки к режиму «Сбалансированный», от 0.5 до 1.5. Действует только в Ngram 4.2.

`decisions.json` пишет Ngram из панели автора: какие каналы приняты и о чём они, темы отдельных видео, исключённые каналы. `auto` — принимать ли очевидное без вопроса; пока автор этого не разрешил, всё ждёт его ответа.

`ratings.json` — что нравится многим: доля понравившегося по каналам, какие каналы смотрят вместе и посты, которые досматривают. Считается только по тем, кто сам согласился на «Общие рекомендации», и только то, что совпало у трёх и более человек. Кто именно что смотрел, здесь не видно, и у остальных вкусы не покидают телефон.

---

Ngram reads this list at most once an hour. People fill it in by hand; nothing here is collected by a program. To add a public channel, edit `catalogue.json` and open a pull request. The owner of a channel can ask in Issues to have it removed.

**board.json** пишет сам Ngram из панели автора: бейджи, объявления, временно отключённые функции. Правки людей в нём не принимаются. Кто получил бейдж и не хочет, чтобы его ID был здесь, может написать в Issues: запись уберут.

`feed.json` is made by `recommend.py` from Issues that people send from the app themselves: one voice per person, no names of people inside. `collections`, `packs` (ready filters), `blocked` and `recipe` in `catalogue.json` are edited by hand.

`decisions.json` is written by the panel of the author: accepted channels, topics that have been put right, excluded channels. `ratings.json` holds what people like together. It is counted only from those who have agreed to it in the app, and holds only what three or more of them have in common.
