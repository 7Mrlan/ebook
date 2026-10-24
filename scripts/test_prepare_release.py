import importlib.util
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location('prepare_release', Path(__file__).with_name('prepare-release.py'))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class ReleaseMetadataTest(unittest.TestCase):
    def test_versions_increase_even_when_source_version_is_unchanged(self):
        first = module.make_manifest(40, '1.9.11', {'versionCode': 37}, 'Notes')
        second = module.make_manifest(40, '1.9.11', first, 'Next notes')
        self.assertEqual((41, 42), (first['versionCode'], second['versionCode']))
        self.assertEqual('1.9.11+build.42', second['versionName'])
        self.assertIn('/7Mrlan/ebook/releases/download/', second['downloadUrl'])
        self.assertNotIn('mirrors', second)
        self.assertEqual('Next notes', second['changelog'])

    def test_source_version_jump_is_preserved_and_names_are_safe(self):
        result = module.make_manifest(100, '2.0.0-rc.1', {'versionCode': 42}, 'Notes')
        self.assertEqual(101, result['versionCode'])
        self.assertEqual('2.0.0-rc.1+build.101', result['versionName'])
        for name in ('../escape', 'v1\nINJECT=x', 'a b'):
            with self.assertRaises(ValueError):
                module.make_manifest(40, name, {}, 'Notes')

    def test_failed_draft_reserves_its_version_for_its_original_commit(self):
        result = module.make_manifest(40, '1.9.11', {'versionCode': 40, 'reservedVersionCode': 41}, '')
        self.assertEqual(42, result['versionCode'])

    def test_android_version_code_limit_fails_before_building(self):
        with self.assertRaises(ValueError):
            module.make_manifest(40, '1.0', {'versionCode': 2100000000}, '')


if __name__ == '__main__':
    unittest.main()
