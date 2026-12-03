# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Add ambiguity flags to the checked desktop segmentation model."""
import argparse
import hashlib
from pathlib import Path


STOCK_SHA256 = "e436efe12ddc598add9540378d6772622a2ad9d7bdb1f9d4c0ab87e3144402a7"
GUARDED_SHA256 = "fbd4c8a767538ff53eca8c10507d68ab81e60bd584a54cb2321f60101b3ba282"
CROPPED_SHA256 = "7cad41c135dfeb88db14465cae8c5b6e15476aff8f9da9b068f44280efc562ba"
COMPARISON_GUARDED_SHA256 = "09fda9265c5216c6870900c02c69c871bc18c339668aaad0c4637f8fb105e0b6"
COMPARISON_CROPPED_SHA256 = "a3c7bf28c7d2201bdbecafac466defe8c96678a739eb3b2d8a92bee9bcbebd51"


def build(stock):
    import onnx
    from onnx import TensorProto, helper

    if onnx.__version__ != "1.19.1":
        raise RuntimeError("Build the guard with onnx==1.19.1")
    if hashlib.sha256(stock).hexdigest() != STOCK_SHA256:
        raise ValueError("Unexpected desktop segmentation model")
    model = onnx.load_model_from_string(stock)
    logits = model.graph.node[-1].input[0]
    model.graph.initializer.extend([
        helper.make_tensor("guard.two", TensorProto.INT64, [1], [2]),
        helper.make_tensor("guard.first", TensorProto.INT64, [1], [0]),
        helper.make_tensor("guard.second", TensorProto.INT64, [1], [1]),
        helper.make_tensor("guard.threshold", TensorProto.FLOAT, [], [0.0001]),
    ])
    model.graph.node.extend([
        helper.make_node("TopK", [logits, "guard.two"], ["guard.scores", "guard.indices"], axis=1),
        helper.make_node("Gather", ["guard.scores", "guard.first"], ["guard.high"], axis=1),
        helper.make_node("Gather", ["guard.scores", "guard.second"], ["guard.low"], axis=1),
        helper.make_node("Sub", ["guard.high", "guard.low"], ["guard.margin"]),
        helper.make_node("LessOrEqual", ["guard.margin", "guard.threshold"], ["guard.retry"]),
    ])
    model.graph.output.append(
        helper.make_tensor_value_info("guard.retry", TensorProto.BOOL, [1, 1, 320, 320])
    )
    onnx.checker.check_model(model)
    guarded = model.SerializeToString()
    if hashlib.sha256(guarded).hexdigest() != GUARDED_SHA256:
        raise ValueError("Unexpected generated DirectML guard")
    return guarded


def build_crop(guarded):
    import onnx
    from onnx import TensorProto as Type, helper as h

    if onnx.__version__ != "1.19.1":
        raise RuntimeError("Build the crop with onnx==1.19.1")
    if hashlib.sha256(guarded).hexdigest() != GUARDED_SHA256:
        raise ValueError("Unexpected guarded desktop segmentation model")
    width, halo = 192, 2
    model = onnx.load_model_from_string(guarded)
    graph = model.graph
    nodes = list(graph.node)
    merge = nodes[35]
    assert (merge.op_type, [node.op_type for node in nodes[36:41]]) == (
        "Concat", ["Conv", "Relu", "Conv", "Relu", "Conv"])
    for node in (nodes[36], nodes[38], nodes[40]):
        attrs = {a.name: h.get_attribute_value(a) for a in node.attribute}
        assert attrs["strides"] == [1, 1]
        assert attrs["dilations"] == [1, 1]
        kernel = 1 if node is nodes[40] else 3
        assert attrs["kernel_shape"] == [kernel, kernel]
        assert attrs["pads"] == [kernel // 2] * 4

    for axis in ("y", "x"):
        graph.input.append(h.make_tensor_value_info(f"crop.{axis}", Type.INT64, [width + 2 * halo]))
    cropped = []
    for i, source in enumerate(list(merge.input)):
        row = f"crop.{i}.rows"
        box = f"crop.{i}.box"
        cropped.extend((h.make_node("Gather", [source, "crop.y"], [row], axis=2),
                        h.make_node("Gather", [row, "crop.x"], [box], axis=3)))
        merge.input[i] = box
    logits = nodes[40].output[0]
    nodes[40].output[0] = "crop.logits.padded"
    for key, values in (("start", [halo, halo]), ("end", [halo+width, halo+width]),
                        ("axes", [2, 3])):
        graph.initializer.append(h.make_tensor(f"crop.{key}", Type.INT64, [2], values))
    trim = h.make_node("Slice", ["crop.logits.padded", "crop.start", "crop.end", "crop.axes"], [logits])
    del graph.node[:]
    graph.node.extend(nodes[:35] + cropped + nodes[35:41] + [trim] + nodes[41:])
    for port in graph.output:
        dimensions = port.type.tensor_type.shape.dim
        for dim in dimensions[-2:]:
            assert dim.dim_value == 320
            dim.dim_value = width
    onnx.checker.check_model(model, full_check=True)
    nodes = list(graph.node)
    merge, first_conv, first_relu, second_conv = nodes[39:43]
    graph.input.append(h.make_tensor_value_info(
        "crop.inside", Type.BOOL, [1, 1, width + 2 * halo, width + 2 * halo]
    ))
    graph.initializer.append(h.make_tensor("crop.zero", Type.FLOAT, [], [0]))
    for name, source, consumer in (
        ("crop.valid_features", merge, first_conv),
        ("crop.valid_activation", first_relu, second_conv),
    ):
        previous = source.output[0]
        assert consumer.input[0] == previous
        position = next(i for i, node in enumerate(nodes) if node is consumer)
        # The stock convolution pads intermediate activations as well as input features.
        nodes.insert(position, h.make_node("Where", ["crop.inside", previous, "crop.zero"], [name]))
        consumer.input[0] = name
    del graph.node[:]
    graph.node.extend(nodes)
    onnx.checker.check_model(model, full_check=True)
    cropped = model.SerializeToString()
    if hashlib.sha256(cropped).hexdigest() != CROPPED_SHA256:
        raise ValueError("Unexpected generated DirectML crop")
    return cropped


def build_comparison_guard(guarded):
    """Compute the two largest finite logits without sorting all six classes."""
    import onnx
    from onnx import TensorProto, helper as h

    if onnx.__version__ != "1.19.1":
        raise RuntimeError("Build the guard with onnx==1.19.1")
    expected = {
        GUARDED_SHA256: COMPARISON_GUARDED_SHA256,
        CROPPED_SHA256: COMPARISON_CROPPED_SHA256,
    }.get(hashlib.sha256(guarded).hexdigest())
    if expected is None:
        raise ValueError("Unexpected DirectML segmentation guard")
    model = onnx.load_model_from_string(guarded)
    graph = model.graph
    nodes = list(graph.node)
    if [node.op_type for node in nodes[-5:]] != ["TopK", "Gather", "Gather", "Sub", "LessOrEqual"]:
        raise ValueError("Unexpected ambiguity guard")
    logits = nodes[-5].input[0]
    removed = {"guard.two", "guard.first", "guard.second"}
    for tensor in list(graph.initializer):
        if tensor.name in removed:
            graph.initializer.remove(tensor)
    graph.initializer.append(h.make_tensor("guard.fast.split", TensorProto.INT64, [6], [1] * 6))
    names = [f"guard.fast.c{i}" for i in range(6)]
    comparisons = [h.make_node("Split", [logits, "guard.fast.split"], names, axis=1)]

    def emit(op, values, name):
        comparisons.append(h.make_node(op, values, [name], name=name))
        return name

    high = [emit("Max", names[i:i + 2], f"guard.fast.high{i}") for i in (0, 2, 4)]
    low = [emit("Min", names[i:i + 2], f"guard.fast.low{i}") for i in (0, 2, 4)]
    a, b, c = high
    ab_max = emit("Max", [a, b], "guard.fast.ab_max")
    ab_min = emit("Min", [a, b], "guard.fast.ab_min")
    emit("Max", [ab_max, c], "guard.high")
    ab_c = emit("Min", [ab_max, c], "guard.fast.ab_c")
    middle = emit("Max", [ab_min, ab_c], "guard.fast.median")
    # The runner-up comes from either the middle pair maximum or the largest pair minimum.
    alternatives = emit("Max", low, "guard.fast.low_max")
    emit("Max", [middle, alternatives], "guard.low")
    del graph.node[:]
    graph.node.extend(nodes[:-5] + comparisons + nodes[-2:])
    onnx.checker.check_model(model, full_check=True)
    payload = model.SerializeToString()
    if hashlib.sha256(payload).hexdigest() != expected:
        raise ValueError("Unexpected generated comparison guard")
    return payload


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("stock", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--crop-output", type=Path)
    variants = parser.add_mutually_exclusive_group()
    variants.add_argument("--comparison-guard", action="store_true",
                          help="use a comparison network for the existing ambiguity check")
    variants.add_argument("--phase-fused", action="store_true",
                          help="use phase-fused decoder stages with the comparison guard")
    parser.add_argument("--fixed-crop", action="store_true",
                        help="specialize the phase-fused crop to the interior starting at (64, 64)")
    args = parser.parse_args()
    if args.fixed_crop and (not args.phase_fused or args.crop_output is None):
        parser.error("--fixed-crop requires --phase-fused and --crop-output")
    stock = args.stock.read_bytes()
    guarded = build(stock)
    cropped = build_crop(guarded) if args.crop_output is not None else None
    if args.comparison_guard or args.phase_fused:
        guarded = build_comparison_guard(guarded)
        if cropped is not None:
            cropped = build_comparison_guard(cropped)
    if args.phase_fused:
        from build_directml_phase import build_phase_models
        guarded, cropped = build_phase_models(stock, guarded, cropped, fixed_crop=args.fixed_crop)
    with args.output.open("xb") as target:
        target.write(guarded)
    if args.crop_output is not None:
        with args.crop_output.open("xb") as target:
            target.write(cropped)


if __name__ == "__main__":
    main()
