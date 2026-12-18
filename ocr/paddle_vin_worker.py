"""PaddleOCR VIN recognition. CLI: one VIN on stdout; --serve: persistent line protocol.

Uses the same PP-OCRv5 mobile models as the verified test_ocr.py.
No images, debug text or output files are created by this script.
"""

import contextlib
import logging
import os
from pathlib import Path
import re
import sys
import warnings

# Limit noisy library output; do not use stdout for anything except protocol.
os.environ.setdefault("PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK", "1")
os.environ.setdefault("HF_HUB_DISABLE_PROGRESS_BARS", "1")
os.environ.setdefault("TOKENIZERS_PARALLELISM", "false")
logging.disable(logging.WARNING)
warnings.filterwarnings("ignore")

VIN = re.compile(r"(?<![A-Z0-9])[A-HJ-NPR-Z0-9]{17}(?![A-Z0-9])")
CYRILLIC_TO_LATIN = str.maketrans("АВСЕНКМРТУХ", "ABCEHKMPTYX")


def extract_vin(text):
    if not text:
        return None

    normalized = str(text).upper().translate(CYRILLIC_TO_LATIN)

    match = VIN.search(normalized)
    if match:
        return match.group(0)

    cleaned = re.sub(r"[^A-Z0-9]", "", normalized)

    if cleaned.startswith("VIN"):
        cleaned = cleaned[3:]

    if VIN.fullmatch(cleaned):
        return cleaned

    # Удаляем одинаковые граничные символы маркировки
    if len(cleaned) == 19:
        candidate = cleaned[1:-1]

        if VIN.fullmatch(candidate):
            return candidate

    return None


def build_ocr():
    from paddleocr import PaddleOCR

    options = dict(
        text_detection_model_name="PP-OCRv5_mobile_det",
        text_recognition_model_name="PP-OCRv5_mobile_rec",
        use_doc_orientation_classify=False,
        use_doc_unwarping=False,
        use_textline_orientation=False,
    )

    # Explicit, local model paths if supplied. Otherwise PaddleOCR will use its
    # existing cache; on first-ever setup it may need to download the models.
    model_root = os.environ.get("OCR_MODEL_ROOT", "").strip()
    if model_root:
        root = Path(model_root).expanduser()
        det = root / "PP-OCRv5_mobile_det"
        rec = root / "PP-OCRv5_mobile_rec"
        if not det.is_dir() or not rec.is_dir():
            raise RuntimeError(f"Не найдены локальные OCR-модели в {root}")
        options["text_detection_model_dir"] = str(det)
        options["text_recognition_model_dir"] = str(rec)

    with contextlib.redirect_stdout(sys.stderr):
        return PaddleOCR(**options)


def recognize(ocr, image_path):
    with contextlib.redirect_stdout(sys.stderr):
        results = ocr.predict(image_path)

    lines = []
    for result in results:
        lines.extend(str(line) for line in result["rec_texts"])

    # Prioritize a VIN identified as a whole OCR line. Then allow VIN split
    # into chunks on its own line, without joining unrelated document labels.
    for line in lines:
        found = extract_vin(line)
        if found:
            return found
    return None


def serve(ocr):
    sys.stdout.write("READY\n")
    sys.stdout.flush()
    for raw in sys.stdin:
        path = raw.rstrip("\r\n")
        try:
            found = recognize(ocr, path)
            sys.stdout.write("VIN\t" + found + "\n" if found else "ERR\tVIN не обнаружен на фотографии\n")
        except Exception as error:
            # Do not include paths or document contents in server logs / protocol.
            sys.stderr.write(f"PaddleOCR inference: {type(error).__name__}\n")
            sys.stdout.write("ERR\tОшибка распознавания изображения\n")
        sys.stdout.flush()


def main():
    if len(sys.argv) != 2:
        print("Использование: python paddle_vin_worker.py <фото.jpg|--serve>", file=sys.stderr)
        return 2
    try:
        ocr = build_ocr()
    except Exception as error:
        if sys.argv[1] == "--serve":
            sys.stdout.write("INIT_ERROR\t" + str(error).replace("\n", " ")[:220] + "\n")
            sys.stdout.flush()
        else:
            print(f"Не удалось запустить PaddleOCR: {error}", file=sys.stderr)
        return 1

    if sys.argv[1] == "--serve":
        serve(ocr)
        return 0

    found = recognize(ocr, sys.argv[1])
    if found:
        print(found)
        return 0
    print("VIN не обнаружен", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
