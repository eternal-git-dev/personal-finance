"""Exercise the running HTTP application. Uses only the Python standard library."""
import os
import time
import unittest
from urllib.error import HTTPError, URLError
from urllib.request import urlopen


class BalanceScenario(unittest.TestCase):
    base = os.environ.get("BASE_URL", "http://127.0.0.1:8080")

    @classmethod
    def setUpClass(cls):
        for attempt in range(30):
            try:
                with urlopen(cls.base + "/balance/0/0", timeout=2):
                    return
            except URLError:
                if attempt == 29:
                    raise
                time.sleep(1)

    def test_income_and_expenses(self):
        for amounts, expected in [("1000/249.90", "750.10"), ("10/30.50", "-20.50")]:
            with self.subTest(amounts=amounts):
                with urlopen(self.base + "/balance/" + amounts, timeout=5) as response:
                    self.assertEqual(response.read().decode(), expected)

    def test_invalid_amount(self):
        with self.assertRaises(HTTPError) as error:
            urlopen(self.base + "/balance/abc/10", timeout=5)
        with error.exception as response:
            self.assertEqual(response.code, 400)


if __name__ == "__main__":
    unittest.main(verbosity=2)
