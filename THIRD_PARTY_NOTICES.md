# Third-party notices

- PaddleOCR Android inference SDK source (PaddlePaddle/PaddleOCR commit `5cf92330404ea5860077b488557bdce2268e980e`) and PP-OCRv6-small model weights: Apache License 2.0. Source files are retained under `app/src/main/java/com/paddle/ocr`; upstream license is in `third_party/PaddleOCR-LICENSE`. Model files are downloaded at runtime from pinned official PaddlePaddle Hugging Face revisions and checked against SHA-256 before use.
- ONNX Runtime Android 1.32.0: MIT License, Microsoft.
- OpenCV Android 4.13.0: Apache License 2.0, OpenCV team.

The downloaded OCR models are public model assets. Patient images and OCR text are processed on-device and are not uploaded to the model host.
