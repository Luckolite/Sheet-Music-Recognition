# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Build the pinned phase-fused variants of the guarded DirectML tile graphs."""
import hashlib

import numpy as np
import onnx
from onnx import helper, numpy_helper


STAGES = (24, 30, 36)
FULL_SHA256 = "9f5208dcf096a04cf3f66c53339b09b459c60b0ed59e35cda5d5eb7e244138e2"
CROP_SHA256 = "6e1d137e32c9cb1d3f6bc202229af1a45403efe3373b51dbda45dd447b17a233"
FIXED_CROP_SHA256 = "7e149f91199f5b9e18c803c2ac6eb2156e3386838851da74b8d10eef6423c1eb"


def _phase_model(stock):
    model = onnx.shape_inference.infer_shapes(onnx.load_from_string(stock), strict_mode=True)
    graph = model.graph
    constants = {value.name: value for value in graph.initializer}
    shapes = {value.name: [dim.dim_value for dim in value.type.tensor_type.shape.dim]
              for value in graph.value_info}
    ops = list(graph.node)
    producers = {value: node for node in ops for value in node.output}
    decoder = [node for node in ops if node.op_type == "Conv" and node.input[0] in producers
               and producers[node.input[0]].op_type == "Concat"]
    assert len(decoder) == len(STAGES)
    replace = {}
    skip = set()
    for stage, conv in zip(STAGES, decoder):
        concat = producers[conv.input[0]]
        up = producers[concat.input[0]]
        assert up.op_type == "Resize"
        attrs = {a.name: helper.get_attribute_value(a) for a in up.attribute}
        assert attrs["mode"] == b"nearest" and attrs["nearest_mode"] == b"floor"
        assert attrs["coordinate_transformation_mode"] == b"tf_half_pixel_for_nn"
        assert numpy_helper.to_array(constants[up.input[2]]).tolist() == [1, 1, 2, 2]
        assert sum(value in node.input for value in up.output for node in ops) == 1
        assert sum(value in node.input for value in concat.output for node in ops) == 1
        skip.update((up.name, concat.name))
        coarse, fine = up.input[0], concat.input[1]
        coarse_channels = shapes[coarse][1]
        weights = numpy_helper.to_array(constants[conv.input[1]])
        coarse_weights = weights[:, :coarse_channels]
        assert coarse_weights.shape[2:] == (3, 3)
        assert weights.shape[1] == coarse_channels + shapes[fine][1]
        pads = next(helper.get_attribute_value(a) for a in conv.attribute if a.name == "pads")
        assert list(pads) == [1, 1, 1, 1]

        base = f"phase_{stage}"
        nodes = []
        phase_outputs = []
        for phase_y in range(2):
            for phase_x in range(2):
                # Sum original float32 coefficients in float64 for each stride-two phase.
                kernel = np.zeros((*coarse_weights.shape[:2], 2, 2), np.float64)
                for y in range(3):
                    for x in range(3):
                        dy = (phase_y + y - 1) // 2 + 1 - phase_y
                        dx = (phase_x + x - 1) // 2 + 1 - phase_x
                        kernel[:, :, dy, dx] += coarse_weights[:, :, y, x]
                name = f"{base}_{phase_y}{phase_x}"
                weight_name = name + "_weights"
                graph.initializer.append(numpy_helper.from_array(kernel.astype(np.float32), weight_name))
                phase_outputs.append(name)
                nodes.append(helper.make_node("Conv", [coarse, weight_name], [name], name=name,
                                              kernel_shape=[2, 2], pads=[1 - phase_y, 1 - phase_x, phase_y, phase_x]))
        planes, expanded = base + "_planes", base + "_expanded"
        nodes.append(helper.make_node("Concat", phase_outputs, [planes], axis=1, name=planes))
        nodes.append(helper.make_node("DepthToSpace", [planes], [expanded], blocksize=2, mode="DCR", name=expanded))
        fine_weights, fine_result = base + "_fine_weights", base + "_fine"
        graph.initializer.append(numpy_helper.from_array(weights[:, coarse_channels:].copy(), fine_weights))
        # Bias stays a single application, in the existing full-size skip convolution.
        nodes.append(helper.make_node("Conv", [fine, fine_weights, conv.input[2]], [fine_result],
                                      name=fine_result, kernel_shape=[3, 3], pads=pads))
        nodes.append(helper.make_node("Add", [expanded, fine_result], list(conv.output), name=base))
        replace[conv.name] = nodes
    output_nodes = []
    for node in ops:
        if node.name not in skip:
            output_nodes.extend(replace.get(node.name, [node]))
    del graph.node[:]
    graph.node.extend(output_nodes)
    del graph.value_info[:]
    used = {value for node in graph.node for value in node.input}
    for entry in list(graph.initializer):
        if entry.name not in used:
            graph.initializer.remove(entry)
    model = onnx.shape_inference.infer_shapes(model, strict_mode=True)
    onnx.checker.check_model(model)
    return model


def _with_guard(phase, comparison):
    model = onnx.ModelProto()
    model.CopyFrom(phase)
    reference = onnx.load_from_string(comparison).graph
    argmax = next(i for i, node in enumerate(reference.node) if node.op_type == "ArgMax")
    assert model.graph.node[-1].SerializeToString() == reference.node[argmax].SerializeToString()
    model.graph.initializer.extend(t for t in reference.initializer if t.name.startswith("guard."))
    model.graph.node.extend(reference.node[argmax + 1:])
    model.graph.output.extend(reference.output[1:])
    return model


def _with_crop(phase, comparison):
    model = onnx.load_from_string(comparison)
    graph = model.graph
    boundary = "Relu__27:0"
    phase_nodes, crop_nodes = list(phase.graph.node), list(graph.node)
    phase_end = next(i for i, node in enumerate(phase_nodes) if boundary in node.output)
    crop_end = next(i for i, node in enumerate(crop_nodes) if boundary in node.output)
    prefix, tail = phase_nodes[:phase_end + 1], crop_nodes[crop_end + 1:]
    resize, gather_y, gather_x = tail[:3]
    assert resize.op_type == "Resize" and resize.input[0] == boundary
    assert list(gather_y.input) == [resize.output[0], "crop.y"]
    assert list(gather_x.input) == [gather_y.output[0], "crop.x"]

    # Preserve the existing edge clipping and the fine skip inputs. The coarse
    # nearest-neighbor source of a clipped fine index j is exactly j // 2.
    init = {t.name: t for t in graph.initializer}
    used = {name for node in prefix + tail for name in node.input}
    for tensor in phase.graph.initializer:
        if tensor.name in used and tensor.name not in init:
            init[tensor.name] = tensor
    del graph.initializer[:]
    graph.initializer.extend(tensor for name, tensor in init.items() if name in used)
    graph.initializer.append(helper.make_tensor("coarse.two", onnx.TensorProto.INT64, [], [2]))
    gather_y.input[0] = boundary
    indices = []
    for gather, axis in ((gather_y, "y"), (gather_x, "x")):
        indices.append(helper.make_node("Div", ["crop." + axis, "coarse.two"], ["coarse." + axis]))
        gather.input[1] = "coarse." + axis
    del graph.node[:]
    graph.node.extend(prefix + [indices[0], gather_y, indices[1], gather_x] + tail[3:])
    del graph.value_info[:]
    return model


def _with_fixed_crop(phase, dynamic):
    graph = dynamic.graph
    nodes = list(graph.node)
    start = next(i for i, node in enumerate(nodes) if node.output[0] == "coarse.y")
    end = next(i for i, node in enumerate(nodes) if node.output[0] == "Relu__29:0")
    final = [node for node in phase.graph.node if node.name.startswith("phase_36_")]
    assert [node.op_type for node in final] == ["Conv"] * 4 + ["Concat", "DepthToSpace", "Conv"]
    assert nodes[end + 1].output[0] == "crop.valid_activation"

    def pair(name, values):
        graph.initializer.append(helper.make_tensor(name, onnx.TensorProto.INT64, [2], values))
        return name

    def slice_node(source, result, first, stop, prefix):
        return helper.make_node("Slice", [source, pair(prefix + ".start", first), pair(prefix + ".end", stop),
                                          "low.axes"], [result])

    pair("low.axes", [2, 3])
    planes = []
    for index, original in enumerate(final[:4]):
        y, x = divmod(index, 2)
        first = pair(f"low.start{index}", [y, x])
        stop = pair(f"low.end{index}", [y + 99, x + 99])
        plane = f"low.plane{index}"
        planes.append(helper.make_node("Slice", ["low.valid", first, stop, "low.axes"], [plane]))
        conv = onnx.NodeProto()
        conv.CopyFrom(original)
        conv.input[0] = plane
        pads, = [attr for attr in conv.attribute if attr.name == "pads"]
        pads.ints[:] = [0, 0, 0, 0]
        planes.append(conv)
    graph.initializer.extend(t for t in phase.graph.initializer if t.name.startswith("phase_36_"))
    # Crop [64,256) with a two-cell halo on each feature plane. Both halos
    # are interior, so pixels used by the retained outputs need no edge mask.
    coarse = slice_node("Relu__27:0", "low.valid", [30, 30], [130, 130], "low.valid.fixed")
    fine = slice_node("Relu__7:0", "crop.fine.valid", [62, 62], [258, 258], "crop.fine.valid.fixed")
    fine_conv = onnx.NodeProto()
    fine_conv.CopyFrom(final[-1])
    fine_conv.input[0] = "crop.fine.valid"
    combined = next(node for node in phase.graph.node if node.name == "phase_36")
    add = helper.make_node("Add", list(combined.input), list(combined.output))
    tail = nodes[end + 2:]
    assert tail[0].input[0] == "crop.valid_activation"
    tail[0].input[0] = nodes[end].output[0]
    del graph.node[:]
    graph.node.extend([*nodes[:start], coarse, *planes, *final[4:6], fine, fine_conv, add, nodes[end], *tail])
    del graph.input[1:]
    used = {name for node in graph.node for name in node.input}
    for tensor in list(graph.initializer):
        if tensor.name not in used:
            graph.initializer.remove(tensor)
    return dynamic


def build_phase_models(stock, comparison, crop=None, *, fixed_crop=False):
    """Build the optional shapes from the pinned stock and comparison guard graphs."""
    phase = _phase_model(stock)

    def checked(model, expected):
        onnx.checker.check_model(model, full_check=True)
        payload = model.SerializeToString()
        if hashlib.sha256(payload).hexdigest() != expected:
            raise ValueError("Unexpected generated phase graph")
        return payload

    full = checked(_with_guard(phase, comparison), FULL_SHA256)
    cropped = None
    if crop is not None:
        dynamic = _with_crop(phase, crop)
        if fixed_crop:
            cropped = checked(_with_fixed_crop(phase, dynamic), FIXED_CROP_SHA256)
        else:
            cropped = checked(dynamic, CROP_SHA256)
    return full, cropped
