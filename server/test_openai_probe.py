import json
import unittest
from unittest.mock import patch, MagicMock
from openai_probe import run_probe, API_URL


class ProbeTest(unittest.TestCase):
    @patch("openai_probe.urllib.request.build_opener")
    def test_fixed_request_and_completed_text(self, factory):
        response = factory.return_value.open.return_value.__enter__.return_value
        response.read.return_value = json.dumps({"status": "completed", "output": [
            {"type": "message", "content": [{"type": "output_text", "text": "OK"}]}]}).encode()
        self.assertEqual(run_probe("dummy", "test-model"), 200)
        request = factory.return_value.open.call_args.args[0]
        self.assertEqual(request.full_url, API_URL)
        self.assertEqual(json.loads(request.data)["input"], "Reply with the word OK.")
        self.assertFalse(json.loads(request.data)["store"])

    @patch("openai_probe.urllib.request.build_opener")
    def test_incomplete_is_not_success(self, factory):
        factory.return_value.open.return_value.__enter__.return_value.read.return_value = b'{"status":"incomplete"}'
        self.assertEqual(run_probe("dummy", "test-model"), 502)


if __name__ == "__main__":
    unittest.main()
