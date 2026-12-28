import unittest
from ouou_lint import lint

H = '@@ -1,2 +1,99 @@ def f():\n'

class HiddenLargeHunk(unittest.TestCase):
    def check(self, chunks, limit):
        self.assertTrue(all(len(c) <= limit for c in chunks), [len(c) for c in chunks])
        self.assertTrue(all(c.startswith('@@ ') for c in chunks))
    def test_no_line_is_lost(self):
        lines = [f'+line {i:03}\n' for i in range(100)]
        chunks = lint.chunk([H + ''.join(lines)], limit=200)
        self.check(chunks, 200)
        got = [l for c in chunks for l in c.splitlines(True) if not l.startswith('@@ ')]
        self.assertEqual(got, lines)
    def test_long_line_is_split_with_its_marker(self):
        for marker in '+- ':
            body = ''.join(chr(97 + i % 26) for i in range(500))
            chunks = lint.chunk([H + marker + body + '\n'], limit=100)
            self.check(chunks, 100)
            parts = [l for c in chunks for l in c.splitlines() if not l.startswith('@@ ')]
            self.assertTrue(all(p.startswith(marker) for p in parts))
            self.assertEqual(''.join(p[1:] for p in parts), body)
    def test_small_hunks_are_still_grouped(self):
        hunks = ['@@ a\n+1\n', '@@ b\n+2\n', '@@ c\n+3\n']
        self.assertEqual(lint.chunk(hunks, limit=100), [''.join(hunks)])
        self.assertEqual(lint.chunk([], limit=100), [])
    def test_mixed_sizes_keep_all_lines(self):
        big = '@@ big @@\n' + ''.join(f'+b{i:02}\n' for i in range(60))
        chunks = lint.chunk(['@@ a @@\n+1\n', big, '@@ z @@\n+2\n'], limit=80)
        self.check(chunks, 80)
        got = [l for c in chunks for l in c.splitlines() if not l.startswith('@@ ')]
        self.assertEqual(got, ['+1'] + [f'+b{i:02}' for i in range(60)] + ['+2'])
