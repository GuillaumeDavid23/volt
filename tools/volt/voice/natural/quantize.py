# Dynamic int8 quantization (MatMul weights) of the VoltNav Natural graphs.
#   python -I quantize.py <model dir>
import sys
from pathlib import Path
from onnxruntime.quantization import QuantType, quantize_dynamic
d = Path(sys.argv[1])
for name in ("lm_step", "flow", "mimi_decoder", "text_embed"):
    src, dst = d / f"{name}.onnx", d / f"{name}.int8.onnx"
    ops = ["Gather"] if name == "text_embed" else ["MatMul"]
    quantize_dynamic(str(src), str(dst), weight_type=QuantType.QInt8, op_types_to_quantize=ops)
    print(name, round(src.stat().st_size / 1e6, 1), "->", round(dst.stat().st_size / 1e6, 1), "MB")
