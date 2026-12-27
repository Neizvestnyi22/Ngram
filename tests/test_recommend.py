"""python -m unittest discover tests"""
import sys, unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from recommend import make, read, votes

LIST = {'channels': [{'name': 'Listed', 'topics': ['TECH'], 'languages': ['en']}], 'blocked': ['Banned_one']}


def issue(who, body, title='[feed] x', at='2027-01-01', **more):
    return {'user': {'login': who, 'type': 'User'}, 'title': title, 'body': body, 'state': 'open', 'created_at': at, **more}


def build(*issues, catalogue=LIST, before={}):
    return {c['name']: c for c in make(catalogue, votes(issues), 'owner', before, 100)['channels']}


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
        self.assertEqual(list(got['a']), ['second'])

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

    def test_since_is_kept(self):
        got = build(issue('owner', '+ newone TECH'), before={'listed': 5})
        self.assertEqual((got['Listed']['since'], got['newone']['since']), (5, 100))


if __name__ == '__main__':
    unittest.main()
