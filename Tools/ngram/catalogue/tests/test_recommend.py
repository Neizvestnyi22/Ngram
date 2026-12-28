"""python -m unittest discover tests"""
import sys, unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from recommend import make, read, votes

LIST = {'channels': [{'name': 'Listed', 'topics': ['TECH'], 'languages': ['en']}], 'blocked': ['Banned_one']}


def issue(who, body, title='[feed] x', at='2027-01-01', **more):
    return {'user': {'login': who, 'type': 'User'}, 'title': title, 'body': body, 'state': 'open', 'created_at': at, **more}


def build(*issues, catalogue=LIST, before={}):
    return {c['name']: c for c in make(catalogue, votes(issues), 'owner', before, 100, {'auto': True})['channels']}


class Recommend(unittest.TestCase):
    def test_lines(self):
        got = read('Hello\n+ @space_ru SCIENCE NONSENSE ru\r\n- Boring1\n+ ab TECH\n+ evil"];$(rm) TECH\nplus words')
        self.assertEqual(got, {'space_ru': (True, 'space_ru', ['SCIENCE'], ['ru']), 'boring1': (False, 'Boring1', [], [])})

    def test_one_stranger_is_not_enough(self):
        self.assertNotIn('newone', build(issue('a', '+ newone TECH')))
        self.assertIn('newone', build(issue('a', '+ newone TECH'), issue('b', '+ newone TECH')))
        self.assertIn('newone', build(issue('Owner', '+ newone TECH')))

    def test_one_person_one_voice(self):
        self.assertNotIn('newone', build(issue('a', '+ newone TECH'), issue('a', '+ newone TECH', at='2027-01-02')))
        got = votes([issue('a', '+ first1 TECH'), issue('a', '+ second TECH', at='2027-02-02')])
        self.assertEqual(set(got['a']), {'first1', 'second'})
        # the newest word about a channel counts
        got = votes([issue('a', '- first1', at='2027-02-02'), issue('a', '+ first1 TECH')])
        self.assertFalse(got['a']['first1'][0])

    def test_several_topics(self):
        got = build(issue('a', '+ newone FOOD TRAVEL HUMOR'), issue('b', '+ newone TRAVEL FOOD'), issue('c', '+ newone FOOD'))['newone']
        self.assertEqual(got['topics'], ['FOOD', 'TRAVEL'])
        self.assertEqual(sum(got['shares']), 100)
        self.assertGreater(got['shares'][0], got['shares'][1])

    def test_a_narrow_topic_brings_the_wide_one(self):
        got = build(issue('owner', '+ newone FOOTBALL'))['newone']
        self.assertEqual((got['topics'], got['shares']), (['FOOTBALL', 'SPORT'], [100, 0]))

    def test_other(self):
        self.assertEqual(build(issue('owner', '+ newone OTHER'))['newone']['topics'], ['OTHER'])
        self.assertEqual(build(issue('owner', '+ newone OTHER FOOD'))['newone']['topics'], ['FOOD'])

    def test_people_may_add_topics_to_the_list(self):
        self.assertEqual(build(*(issue(f'p{i}', '+ Listed SPACE') for i in range(3)))['Listed']['topics'], ['SPACE', 'TECH', 'SCIENCE'])

    def test_hot(self):
        at = {'at': '1970-04-08'}
        self.assertIn('hot', build(issue('a', '+ newone TECH', **at), issue('b', '+ newone TECH', **at))['newone'])
        self.assertNotIn('hot', build(issue('a', '+ newone TECH', at='1970-01-02'), issue('b', '+ newone TECH', **at))['newone'])

    def test_what_does_not_count(self):
        for more in ({'state': 'closed'}, {'title': 'bug'}, {'pull_request': {}}):
            self.assertEqual(votes([issue('a', '+ newone TECH', **more)]), {})
        self.assertEqual(votes([{**issue('a', '+ newone TECH'), 'user': {'login': 'x', 'type': 'Bot'}}]), {})
        self.assertNotIn('Banned_one', build(issue('owner', '+ Banned_one TECH')))

    def test_votes_against(self):
        self.assertLess(build(issue('a', '- Listed'))['Listed']['score'], build()['Listed']['score'])
        self.assertNotIn('Listed', build(*(issue(f'p{i}', '- Listed') for i in range(3))))

    def test_near(self):
        people = [issue(f's{i}', '+ rockets SCIENCE\n+ planets SCIENCE') for i in range(4)] + [issue(f'f{i}', '+ recipes FOOD\n+ baking1 FOOD') for i in range(4)]
        got = build(*people, issue('mix', '+ rockets SCIENCE\n+ recipes FOOD'))
        self.assertIn('planets', got['rockets']['near'])
        # what a single person likes together is nobody's business
        self.assertNotIn('recipes', got['rockets']['near'])

    def test_no_names_of_people(self):
        self.assertNotIn('secret_person', str(make(LIST, votes([issue('secret_person', '+ newone TECH'), issue('b', '+ newone TECH')]), 'owner', {}, 1)))

    def test_decisions(self):
        said = votes([issue('a', '+ newone TECH ru\n+ other1 FOOD'), issue('b', '+ other1 FOOD')])
        def feed(**decisions):
            made = make(LIST, said, 'owner', {}, 100, {'v': 1, **decisions})
            return {c['name']: c for c in made['channels']}, made.get('waiting', [])
        got, waiting = feed(auto=True)
        self.assertEqual((set(got), waiting), ({'Listed', 'other1'}, [{'name': 'newone', 'topics': ['TECH'], 'languages': ['ru'], 'people': 1}]))
        # unless the author has allowed it, even two people wait for an answer
        got, waiting = feed()
        self.assertEqual((set(got), [w['name'] for w in waiting]), ({'Listed'}, ['other1', 'newone']))
        got, waiting = feed(auto=True, channels={'newone': {'name': 'newone', 'topics': 'SPACE HUMOR', 'languages': 'ru'}, 'other1': {'name': 'other1', 'topics': 'TRAVEL', 'listed': False}}, settled={'+newone': 5})
        self.assertEqual((got['newone']['topics'][0], got['other1']['topics'], waiting), ('SPACE', ['TRAVEL'], []))
        got, waiting = feed(settled={'+newone': 5, '+other1': 5}, blocked=['Listed'])
        self.assertEqual((got, waiting), ({}, []))
        for odd in ([], {'channels': [], 'settled': 3, 'blocked': {}}, {'channels': {'x': 1, 'ab': {'name': 'ab', 'topics': 'TECH'}, 'evil': {'name': 'other', 'topics': 'TECH'}}}):
            self.assertEqual({c['name'] for c in make(LIST, said, 'owner', {}, 100, odd)['channels']}, {'Listed'})

    def test_since_is_kept(self):
        got = build(issue('owner', '+ newone TECH'), before={'listed': 5})
        self.assertEqual((got['Listed']['since'], got['newone']['since']), (5, 100))


if __name__ == '__main__':
    unittest.main()
