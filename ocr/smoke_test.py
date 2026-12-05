"""Explicit integration check: downloads models if absent and performs real inference.

Run separately from unit tests: python ocr/smoke_test.py
"""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
import sys

from PIL import Image, ImageDraw, ImageFont


def main():
    expected = "YV1CM713691510241"
    with TemporaryDirectory(prefix="ocr-smoke-") as directory:
        path = Path(directory) / "vin.png"
        image = Image.new("RGB", (1200, 200), "white")
        ImageDraw.Draw(image).text((40, 60), "VIN: " + expected,
                                  font=ImageFont.load_default(size=60), fill="black")
        image.save(path)
        worker = Path(__file__).with_name("paddle_vin_worker.py")
        result = subprocess.run(
            [sys.executable, "-u", str(worker), "--serve"],
            input=f"{path}\n{path}\n", text=True, capture_output=True, timeout=180,
        )
        expected_output = ["READY", "VIN\t" + expected, "VIN\t" + expected]
        if result.returncode != 0 or result.stdout.splitlines() != expected_output:
            raise AssertionError(f"Worker protocol failed: {result.stdout}\n{result.stderr[-2000:]}")
        print("PaddleOCR worker OK: READY and two VIN responses")


if __name__ == "__main__":
    main()
