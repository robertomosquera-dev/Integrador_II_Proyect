"""Configuration tests without HTTP, database, Redis or Kafka."""
import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from config import load_environment, get_setting, require_setting


class ConfigurationTest(unittest.TestCase):
    def test_development_defaults_are_effective_without_dotenv(self):
        with tempfile.TemporaryDirectory() as directory, patch.dict(os.environ, {}, clear=True):
            load_environment(Path(directory))
            self.assertEqual(get_setting('DB_USER'), 'root')
            self.assertEqual(get_setting('DB_NAME'), 'users_bank')
            self.assertEqual(get_setting('KAFKA_BOOTSTRAP_SERVERS'), 'localhost:9092')
            self.assertTrue(bool(require_setting('ACCOUNT_INTERNAL_TOKEN')))
            self.assertNotEqual(get_setting('ACCOUNT_INTERNAL_TOKEN'), get_setting('NOTIFICATION_INTERNAL_TOKEN'))

    def test_explicit_environment_wins_and_local_dotenv_precedes_dotenv(self):
        with tempfile.TemporaryDirectory() as directory, patch.dict(os.environ, {'DB_NAME':'isolated_test'}, clear=True):
            root=Path(directory)
            (root/'.env').write_text('DB_PORT=1234\nAUDIENCE=not-selected\n')
            (root/'.env.local').write_text('DB_PORT=5678\nAUDIENCE=local-test\n')
            load_environment(root)
            self.assertEqual(get_setting('DB_NAME'), 'isolated_test')
            self.assertEqual(get_setting('DB_PORT'), '5678')
            self.assertEqual(get_setting('AUDIENCE'), 'local-test')
            os.environ['DB_PORT']='9876'
            self.assertEqual(get_setting('DB_PORT'), '9876')

    def test_dotenv_fallback_and_production_do_not_receive_dev_defaults(self):
        with tempfile.TemporaryDirectory() as directory, patch.dict(os.environ, {'APP_ENV':'production'}, clear=True):
            root=Path(directory)
            (root/'.env').write_text('ISSUER=production-test\n')
            load_environment(root)
            self.assertEqual(get_setting('ISSUER'), 'production-test')
            self.assertIsNone(get_setting('DB_PASSWORD'))
            with self.assertRaises(RuntimeError):require_setting('DB_PASSWORD')

if __name__=='__main__':unittest.main()
