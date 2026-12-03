#!/usr/bin/env python3
# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Generate the optional Java CPU segmentation graph recipe from the pinned v3 ONNX model.

Development environment requires onnx 1.17.0. The recipe keeps the encoder unchanged
and applies the same spatial alignment as the Android decoder-core recipe. The stock
weights are reused by the Java runtime. The generator never consumes score inputs.
"""

import argparse
from hashlib import sha256
from pathlib import Path
import struct

import numpy as np
import onnx
from onnx import TensorProto as T, helper as h, numpy_helper as nh

STOCK_SHA256 = "e436efe12ddc598add9540378d6772622a2ad9d7bdb1f9d4c0ab87e3144402a7"
CORE_SHA256 = "c798d856e00835a90b1e0dad162f7df29216069597eddbce658f3018fa85756c"
RECIPE_SHA256 = "4d85461b07f70aefd0dcfa68c6f5928b7417c7fd917468e247c2bcd7fdae22e2"


def decoder_core(data):
    if onnx.__version__ != "1.17.0":
        raise ValueError("Recipe generation requires onnx 1.17.0")
    if sha256(data).hexdigest() != STOCK_SHA256:
        raise ValueError("Unexpected stock segmentation model")
    model=onnx.load_from_string(data)
    graph=model.graph
    old=list(graph.node)
    del graph.node[:]
    del graph.value_info[:]
    assert len(graph.input)==len(graph.output)==1
    for name in ('crop_row_block','crop_col_block'):
        graph.input.append(h.make_tensor_value_info(name,T.INT64,[1]))
    for spatial in graph.output[0].type.tensor_type.shape.dim[-2:]:
        assert spatial.dim_value==320
        spatial.dim_value=192

    def const(name, values):
        graph.initializer.append(nh.from_array(np.array(values,np.int64),name))
        return name

    def gather(value, tag, length, factor, first=0):
        for axis, coordinate in enumerate(('crop_row_block','crop_col_block'),2):
            prefix=f'core_{tag}_{axis}'
            indices=const(prefix+'_base',range(first,first+length))
            if factor:
                offset=coordinate
                if factor!=1:
                    offset=prefix+'_offset'
                    graph.node.append(h.make_node('Mul',[coordinate,const(prefix+'_step',[factor])],
                                                  [offset],name=offset))
                shifted=prefix+'_indices'
                graph.node.append(h.make_node('Add',[indices,offset],[shifted],name=shifted))
                indices=shifted
            out=prefix+'_out'
            graph.node.append(h.make_node('Gather',[value,indices],[out],axis=axis,name=out))
            value=out
        return value

    resize=0
    concat=0
    convs=0
    previous_resize=None
    pending_convs=0
    for n in old:
        if n.op_type=='Resize':
            assert pending_convs==0 and len(n.input) in (3,4)
            if resize==0:
                n.input[0]=gather(n.input[0],'root',28,1)
            elif resize==2:
                n.input[0]=gather(n.input[0],'local',98,0,1)
            previous_resize=n.output[0]
            resize+=1
        elif n.op_type=='Concat':
            index=[j for j,v in enumerate(n.input) if v!=previous_resize]
            assert len(n.input)==2 and len(index)==1 and resize==concat+1
            skip=index[0]
            length,factor,first=[(56,2,0),(104,4,4),(196,8,14)][concat]
            n.input[skip]=gather(n.input[skip],f'skip{concat}',length,factor,first)
            pending_convs=2
            concat+=1
        elif n.op_type=='Conv' and pending_convs:
            attrs={v.name:v for v in n.attribute}
            assert list(attrs['kernel_shape'].ints)==[3,3]
            assert list(attrs['pads'].ints)==[1,1,1,1] and list(attrs['strides'].ints)==[1,1]
            attrs['pads'].ints[:]=[0,0,0,0]
            pending_convs-=1
            convs+=1
        graph.node.append(n)
    assert (resize,concat,convs,pending_convs)==(3,3,6,0)
    onnx.checker.check_model(model,full_check=True)

    graph_bytes = model.SerializeToString()
    if sha256(graph_bytes).hexdigest() != CORE_SHA256:
        raise ValueError("Generated core segmentation graph checksum mismatch")
    return graph_bytes


def varint(data,at):
    result=0
    for shift in range(0,64,7):
        part=data[at]
        at+=1
        result|=(part&127)<<shift
        if not part&128:
            return result,at
    raise ValueError('Invalid protobuf varint')

def spans(data,start,end):
    at=start
    while at<end:
        begin=at
        tag,at=varint(data,at)
        field,wire=divmod(tag,8)
        assert field
        if wire==2:
            size,at=varint(data,at)
            payload=at
            at+=size
        elif wire==0:
            payload=at
            _,at=varint(data,at)
        elif wire in (1,5):
            payload=at
            at+=8 if wire==1 else 4
        else:
            raise ValueError(f'Unexpected protobuf wire {wire}')
        assert at<=end
        yield field,begin,payload,at

def initializer_spans(model):
    (_,_,start,end),=[s for s in spans(model,0,len(model)) if s[0]==7]
    return [(begin,stop) for field,begin,_,stop in spans(model,start,end) if field==5]

def reconstruct(original, compact):
    magic,offset,span,prefix=struct.unpack_from('>4sIII',compact)
    if (magic!=b'OCG1' or not span or offset+span>len(original)
            or prefix>len(compact)-16):
        raise ValueError('Invalid core graph recipe')
    return compact[16:16+prefix]+original[offset:offset+span]+compact[16+prefix:]



def make_recipe(stock, core):
    stock_records=initializer_spans(stock)
    core_records=initializer_spans(core)
    assert len(stock_records)==37 and len(core_records)==53
    for a,b in zip(stock_records,core_records):
        assert stock[slice(*a)]==core[slice(*b)]
    for rows in (stock_records,core_records[:len(stock_records)]):
        assert all(a[1]==b[0] for a,b in zip(rows,rows[1:]))
    start,size=stock_records[0][0],stock_records[-1][1]-stock_records[0][0]
    split=core_records[0][0]
    recipe=struct.pack('>4sIII',b'OCG1',start,size,split)+core[:split]+core[split+size:]
    assert len(recipe) < 32 * 1024

    assert reconstruct(stock,recipe)==core
    return recipe


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path)
    parser.add_argument("recipe", type=Path)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    stock = args.model.read_bytes()
    recipe = make_recipe(stock, decoder_core(stock))
    if sha256(recipe).hexdigest() != RECIPE_SHA256:
        parser.error("Generated CPU core recipe checksum mismatch")
    if args.check:
        if args.recipe.read_bytes() != recipe:
            parser.error("CPU core recipe differs from the verified graph")
    else:
        with args.recipe.open("xb") as out:
            out.write(recipe)
    print(f"Verified {len(recipe):,}-byte CPU core recipe")


if __name__ == "__main__":
    main()
