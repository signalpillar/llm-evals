import contextlib, io, json, sys, unittest
from unittest import mock
from ouou_lint import cli, lint
from test_lint import DIFF, RULE, write_rules

def run(score, *extra):
    ask = lambda state, qs: {'answers': {k: {'noul': score} for k in qs}}
    out, err = io.StringIO(), io.StringIO()
    with mock.patch.object(lint, 'jev_asker', lambda *a, **k: ask), mock.patch.object(sys, 'stdin', io.StringIO(DIFF)), \
         contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
        code = cli.main(['lint', '--rules', write_rules(RULE), *extra])
    return code, out.getvalue()

class HiddenJsonOutput(unittest.TestCase):
    def test_findings(self):
        code, out = run(0.9, '--format', 'json')
        self.assertEqual(code, 1)
        self.assertEqual(json.loads(out), [{'path': 'workflows/a.yaml', 'rule': 'r1', 'score': 0.9, 'why': 'w', 'fix': 'f',
                                            'source': {'name': 'src', 'url': 'https://example.com/SKILL.md'}}])
    def test_no_findings(self):
        code, out = run(0.1, '--format', 'json')
        self.assertEqual((code, json.loads(out)), (0, []))
    def test_text_is_unchanged(self):
        text = 'workflows/a.yaml: r1 (0.90)\n  why: w\n  fix: f\n  source: src https://example.com/SKILL.md\n'
        self.assertEqual(run(0.9), (1, text))
        self.assertEqual(run(0.9, '--format', 'text'), (1, text))
        self.assertEqual(run(0.1), (0, ''))
    def test_readme_names_the_option(self):
        self.assertIn('--format', open('README.md').read())
