import json, subprocess, tempfile, unittest
from pathlib import Path
from ouou_lint import lint
from test_lint import RULE, rules

NAMES = ['my notes.yaml', 'café.yaml', '日本 語.yaml', 'plain.yaml', 'a "quoted" name.yaml', 'dir with space/ü.yaml']

def git_diff(names):
    d = tempfile.mkdtemp()
    run = lambda *a: subprocess.run(['git', '-c', 'user.name=t', '-c', 'user.email=t@t', *a], cwd=d, check=True, capture_output=True, text=True).stdout
    run('init', '-q')
    for n in names:
        p = Path(d) / n; p.parent.mkdir(parents=True, exist_ok=True); p.write_text('a: 1\n')
    run('add', '-A'); run('commit', '-qm', 'x')
    for n in names:
        (Path(d) / n).write_text('a: 1\nb: 2\n')
    return run('diff')

class HiddenFileNames(unittest.TestCase):
    def test_split_diff_gives_real_names(self):
        self.assertEqual(sorted(lint.split_diff(git_diff(NAMES))), sorted(NAMES))
    def test_space_and_accent_from_the_report(self):
        self.assertEqual(sorted(lint.split_diff(git_diff(NAMES[:2]))), sorted(NAMES[:2]))
    def test_findings_show_real_names(self):
        ask = lambda state, qs: {'answers': {k: {'noul': 1.0} for k in qs}}
        found = lint.lint_diff(git_diff(NAMES[:2]), rules({**RULE, 'paths': ['*.yaml']}), ask)
        self.assertEqual(sorted(f.path for f in found), sorted(NAMES[:2]))
    def test_deleted_file_is_still_skipped(self):
        self.assertEqual(lint.split_diff('diff --git a/x y.yaml b/x y.yaml\n--- a/x y.yaml\t\n+++ /dev/null\n@@ -1 +0,0 @@\n-gone\n'), {})
