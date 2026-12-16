"""Detektor orang YOLO (Ultralytics). Hanya kelas 0 (person) di dataset COCO."""

from __future__ import annotations

from .tracker import Box, Detection


def auto_device() -> str:
    try:
        import torch

        if torch.cuda.is_available():
            return "cuda:0"
        if torch.backends.mps.is_available():
            return "mps"
    except Exception:  # noqa: BLE001
        pass
    return "cpu"


class YoloPersonDetector:
    def __init__(self, model: str = "yolo11n.pt", device: str | None = None, conf: float = 0.35, imgsz: int = 640) -> None:
        from ultralytics import YOLO

        self.model = YOLO(model)
        self.device = device or auto_device()
        self.conf = conf
        self.imgsz = imgsz

    def detect(self, frame) -> list[Detection]:
        result = self.model.predict(
            frame,
            classes=[0],
            conf=self.conf,
            imgsz=self.imgsz,
            device=self.device,
            verbose=False,
        )[0]
        boxes = result.boxes
        return [
            Detection(Box(*xyxy).clamped(), float(conf))
            for xyxy, conf in zip(boxes.xyxyn.tolist(), boxes.conf.tolist())
        ]
