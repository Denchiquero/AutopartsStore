import unittest
from paddle_vin_worker import extract_vin, recognize


class FakeOcr:
    def predict(self, image_path):
        return [{"rec_texts": ["Двигатель", "VIN: YV1CM713691510241", "ПТС"]}]


class WorkerTests(unittest.TestCase):
    def test_vin_in_line(self):
        self.assertEqual(extract_vin("VIN: YV1CM713691510241"), "YV1CM713691510241")

    def test_vin_with_spaces(self):
        self.assertEqual(extract_vin("VIN: YV1 CM713691510241"), "YV1CM713691510241")

    def test_forbidden_letters(self):
        self.assertIsNone(extract_vin("YV1CM71369I510241"))

    def test_extract_only_vin_from_document(self):
        self.assertEqual(recognize(FakeOcr(), "unused.jpg"), "YV1CM713691510241")


if __name__ == "__main__":
    unittest.main()
