"""Regression checks for the file-backed Lambda Transform path."""
import csv
import io
import json
import os
import sys
import tempfile
import types
import unittest
from pathlib import Path
from unittest.mock import patch

from tlq.transform.handler import lambda_handler, transform_csv, transform_file

ROOT = Path(__file__).resolve().parents[2]
FIXTURES = ROOT / 'tests' / 'fixtures'


class ChunkedBody:
    def __init__(self, contents):
        self.contents = contents
        self.closed = False

    def iter_chunks(self, chunk_size):
        # Split within records and multibyte characters, as network reads can.
        for start in range(0, len(self.contents), 7):
            yield self.contents[start:start + 7]

    def close(self):
        self.closed = True


class FakeS3:
    def __init__(self, contents, fail_upload=False):
        self.body = ChunkedBody(contents)
        self.uploads = {}
        self.upload_paths = []
        self.fail_upload = fail_upload

    def get_object(self, **kwargs):
        return {'Body': self.body}

    def put_object(self, **kwargs):
        body = kwargs['Body']
        # Require file-backed uploads; do not silently regress to bytes buffers.
        assert hasattr(body, 'read') and Path(body.name).is_file()
        self.upload_paths.append(Path(body.name))
        if self.fail_upload:
            raise OSError('simulated storage failure')
        self.uploads[kwargs['Key']] = body.read()


class TransformFileTests(unittest.TestCase):
    def invoke(self, s3):
        event = {
            'contract_version': 1, 'run_id': 'file-test', 'stage': 'transform',
            'input': {'bucket': 'test', 'key': 'input.csv'},
            'output': {'bucket': 'test', 'prefix': 'runs/file-test/python/'},
        }
        with (
            patch.dict(os.environ, {'TLQ_IMPLEMENTATION': 'python'}),
            patch.dict(sys.modules, {'boto3': types.SimpleNamespace(client=lambda _: s3)}),
        ):
            return lambda_handler(event, None)

    def test_file_outputs_match_fixtures_and_original_dataset(self):
        for source in (FIXTURES / 'sales-input.csv', ROOT / 'data' / '100 Sales Records.csv'):
            with self.subTest(source=source), tempfile.TemporaryDirectory() as directory:
                cleaned = Path(directory) / 'cleaned.csv'
                diagnostics = Path(directory) / 'diagnostics.json'
                counts = transform_file(source, cleaned, diagnostics)
                expected_csv, expected_json, expected_counts = transform_csv(source.read_bytes())
                self.assertEqual(cleaned.read_bytes(), expected_csv)
                self.assertEqual(json.loads(diagnostics.read_bytes()), json.loads(expected_json))
                self.assertEqual(counts, expected_counts)
                if source.name == 'sales-input.csv':
                    self.assertEqual(cleaned.read_bytes(), (FIXTURES / 'sales-cleaned.expected.csv').read_bytes())
                    self.assertEqual(json.loads(diagnostics.read_bytes()), json.loads((FIXTURES / 'sales-diagnostics.expected.json').read_bytes()))

    def test_bom_crlf_and_quoted_unicode_match_existing_behavior(self):
        source = (ROOT / 'data' / '100 Sales Records.csv').read_bytes()
        rows = list(csv.reader(io.StringIO(source.decode(), newline="")))
        rows[1][0] = 'Austrália,\nregion'
        output = io.StringIO(newline="")
        csv.writer(output, lineterminator="\r\n").writerows(rows)
        source = b'\xef\xbb\xbf' + output.getvalue().encode()
        s3 = FakeS3(source)
        response = self.invoke(s3)
        cleaned, diagnostics, counts = transform_csv(source)
        self.assertEqual(response['status'], 'ok')
        self.assertEqual(response['counts'], counts)
        self.assertEqual(s3.uploads[response['output']['key']], cleaned)
        self.assertEqual(json.loads(s3.uploads[response['diagnostics']['key']]), json.loads(diagnostics))
        self.assertTrue(s3.body.closed)
        self.assertTrue(all(not path.parent.exists() for path in s3.upload_paths))

    def test_invalid_encoding_and_malformed_csv_publish_nothing(self):
        valid = (FIXTURES / 'sales-input.csv').read_bytes()
        header = valid.split(b'\n', 1)[0] + b'\n'
        for source in (b'', b'wrong,header\n', header + b'\xff', header + b'"unterminated', header + b'one,two\n'):
            with self.subTest(source=source):
                s3 = FakeS3(source)
                response = self.invoke(s3)
                self.assertEqual(response['status'], 'error')
                self.assertEqual(response['error']['code'], 'INPUT_FORMAT_ERROR')
                self.assertEqual(s3.uploads, {})
                self.assertTrue(s3.body.closed)

    def test_upload_failure_removes_temporary_files(self):
        s3 = FakeS3((FIXTURES / 'sales-input.csv').read_bytes(), fail_upload=True)
        response = self.invoke(s3)
        self.assertEqual(response['error']['code'], 'STORAGE_ERROR')
        self.assertTrue(all(not path.parent.exists() for path in s3.upload_paths))

    def test_repeated_invocations_use_fresh_temporary_directories(self):
        paths = []
        for _ in range(2):
            s3 = FakeS3((FIXTURES / 'sales-input.csv').read_bytes())
            self.assertEqual(self.invoke(s3)['status'], 'ok')
            paths.append(s3.upload_paths[0].parent)
        self.assertNotEqual(*paths)
