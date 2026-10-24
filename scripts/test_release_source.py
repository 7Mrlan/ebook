import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name('check-release-source.sh').resolve()


class ReleaseSourceTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.git('init', '-q')
        self.git('config', 'user.email', 'test@example.invalid')
        self.git('config', 'user.name', 'Test')
        self.commit('app/code.kt', 'first')
        self.source = self.git('rev-parse', 'HEAD').strip()

    def git(self, *args):
        return subprocess.check_output(['git', *args], cwd=self.root, text=True, stderr=subprocess.DEVNULL)

    def commit(self, name, content):
        file = self.root / name
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(content)
        self.git('add', name)
        self.git('commit', '-qm', 'test')

    def check(self):
        return subprocess.run(['bash', str(SCRIPT), self.source, 'HEAD'], cwd=self.root,
                              stdout=subprocess.PIPE, stderr=subprocess.PIPE).returncode

    def test_manifest_sync_and_documentation_do_not_strand_queued_releases(self):
        self.commit('README.md', 'docs')
        self.commit('update.json', '{}')
        self.commit('release/update.json', '{}')
        self.assertEqual(0, self.check())

    def test_new_application_code_blocks_old_source_from_becoming_latest(self):
        self.commit('app/code.kt', 'new behavior')
        self.assertNotEqual(0, self.check())

    def test_changed_release_logic_blocks_old_source(self):
        self.commit('.github/workflows/android-release.yml', 'new logic')
        self.assertNotEqual(0, self.check())
