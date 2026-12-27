# Открытый список каналов Ngram · Open list of channels

Ngram читает [catalogue.json](catalogue.json) не чаще раза в час и берёт отсюда каналы и слова для ленты клипов. Список люди заполняют руками: никто не собирает его программой и не копирует сюда чужие посты, подписчиков или просмотры.

**Добавить канал.** Откройте `catalogue.json`, нажмите карандаш, допишите строку в `channels` и отправьте предложение:

```json
{"name": "имя_без_собаки", "topics": ["SCIENCE"], "languages": ["ru"]}
```

- Только открытые каналы, где сами выкладывают видео.
- Не подходят: обман, чужие видео без разрешения, эротика, насилие, личные данные.
- Хозяин канала может попросить убрать его: напишите в Issues, канал уберут без вопросов.

Темы: `NEWS HUMOR TECH SCIENCE GAMES MOVIES MUSIC SPORT TRAVEL FOOD ANIMALS ART CARS DIY POLITICS BUSINESS CRYPTO HEALTH FASHION EDUCATION BOOKS PSYCHOLOGY HISTORY FAMILY NATURE ANIME STARS HOME DANCE AI BIOTECH INSPIRATION`.

`tags` — слова к темам. Они нужны, только если в настройках ленты включён поиск по тегам.

**Посоветовать каналы.** В Ngram: клипы → «Найти ещё» → «Посоветовать каналы». Приложение откроет готовый Issue, а отправите его вы сами. Он виден всем под вашим именем на GitHub. Считается последний открытый Issue каждого человека; закройте его, и ваш голос исчезнет.

`feed.json` собирает `recommend.py`: раз в два часа и после каждого нового совета. Там оценки каналов и то, какие каналы советуют вместе. Имён людей в файле нет. Канал, которого нет в `catalogue.json`, появляется, когда его посоветуют двое или хозяин проекта. Править `feed.json` руками бесполезно.

- `collections` — подборки каналов; `until` — до какого дня показывать.
- `packs` — готовые фильтры: слова, посты с которыми человек может скрыть одним переключателем.
- `blocked` — каналы, которые не попадут в рекомендации.
- `recipe` — поправки к режиму «Сбалансированный», от 0.5 до 1.5.

Что смотрит человек, сюда не попадает: вкусы хранятся на его телефоне.

---

Ngram reads this list at most once an hour. People fill it in by hand; nothing here is collected by a program. To add a public channel, edit `catalogue.json` and open a pull request. The owner of a channel can ask in Issues to have it removed.

**board.json** пишет сам Ngram из панели автора: бейджи, объявления, временно отключённые функции. Правки людей в нём не принимаются. Кто получил бейдж и не хочет, чтобы его ID был здесь, может написать в Issues: запись уберут.

`feed.json` is made by `recommend.py` from Issues that people send from the app themselves: one voice per person, no names of people inside. `collections`, `packs` (ready filters), `blocked` and `recipe` in `catalogue.json` are edited by hand.
