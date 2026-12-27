"""Repack the TQ1_0 tensors of a GGUF as TQ2_0, without loss.

Both types store 256 ternary values (-1, 0, +1) and one f16 scale per block.
Only the packing changes: base-3 digits (54 bytes) become 2-bit fields (66 bytes).
The scale bytes are copied as they are. The Metal backend has TQ2_0 kernels only.

Usage: repack_tq2.py repack|verify SOURCE.gguf TARGET.gguf
"""
import os
import sys
from concurrent.futures import ThreadPoolExecutor

import numpy as np
from gguf import GGMLQuantizationType as T, GGUFReader, GGUFValueType, GGUFWriter
from gguf.quants import dequantize

FTYPE_TQ2_0 = 37
CHUNK_ROWS = 256
POW3 = np.array([1, 3, 9, 27, 81], dtype=np.uint8)
SHIFT = np.array([0, 2, 4, 6], dtype=np.uint8)


def trits(packed, digits):
    """(n, bytes) base-3 bytes -> (n, digits * bytes) values 0, 1, 2."""
    q = packed[:, None, :] * POW3[:digits, None]  # wraps modulo 256 by design
    return ((q.astype(np.uint16) * 3) >> 8).astype(np.uint8).reshape(len(packed), -1)


def repack_rows(rows):
    b = np.asarray(rows).reshape(-1, 54)
    t = np.concatenate([trits(b[:, :32], 5), trits(b[:, 32:48], 5), trits(b[:, 48:52], 4)], axis=1)
    q = np.bitwise_or.reduce(t.reshape(-1, 2, 4, 32) << SHIFT[:, None], axis=2)
    return np.concatenate([q.reshape(-1, 64), b[:, 52:]], axis=1).reshape(len(rows), -1)


def chunks(n):
    return [slice(i, i + CHUNK_ROWS) for i in range(0, n, CHUNK_ROWS)]


def repack(src, dst, pool):
    reader = GGUFReader(src)
    tmp = dst + ".partial"
    writer = GGUFWriter(tmp, reader.fields["general.architecture"].contents())
    for f in reader.fields.values():
        if f.name.startswith("GGUF.") or f.name == "general.architecture":
            continue
        value = FTYPE_TQ2_0 if f.name == "general.file_type" else f.contents()
        sub = f.types[-1] if f.types[0] == GGUFValueType.ARRAY else None
        writer.add_key_value(f.name, value, f.types[0], sub_type=sub)
    for t in reader.tensors:
        if t.tensor_type == T.TQ1_0:
            shape = (*t.data.shape[:-1], t.data.shape[-1] // 54 * 66)
            writer.add_tensor_info(t.name, shape, np.dtype(np.uint8), int(np.prod(shape)), T.TQ2_0)
        else:
            writer.add_tensor_info(t.name, t.data.shape, t.data.dtype, t.data.nbytes, t.tensor_type)
    writer.write_header_to_file()
    writer.write_kv_data_to_file()
    writer.write_ti_data_to_file()
    count = 0
    for t in reader.tensors:
        data = t.data
        if t.tensor_type == T.TQ1_0:
            assert data.ndim == 2, t.name
            data = np.concatenate(list(pool.map(lambda s: repack_rows(t.data[s]), chunks(len(t.data)))))
            count += 1
        writer.write_tensor_data(data)
    writer.close()
    os.replace(tmp, dst)
    print(f"repacked {count} of {len(reader.tensors)} tensors")


def verify(src, dst, pool):
    a, b = GGUFReader(src), GGUFReader(dst)
    assert [t.name for t in a.tensors] == [t.name for t in b.tensors], "tensor names differ"
    names = lambda r: {k for k in r.fields if not k.startswith("GGUF.")}
    assert names(a) == names(b), "metadata keys differ"
    for k in names(a) - {"general.file_type"}:
        assert a.fields[k].types == b.fields[k].types, k
        assert a.fields[k].contents() == b.fields[k].contents(), k
    weights = 0
    for x, y in zip(a.tensors, b.tensors):
        assert list(x.shape) == list(y.shape), x.name
        if x.tensor_type == T.TQ1_0:
            assert y.tensor_type == T.TQ2_0, x.name
            same = lambda s: np.array_equal(dequantize(x.data[s], T.TQ1_0), dequantize(y.data[s], T.TQ2_0))
            assert all(pool.map(same, chunks(len(x.data)))), f"{x.name}: weights differ"
            weights += int(x.n_elements)
        else:
            assert x.tensor_type == y.tensor_type and x.data.tobytes() == y.data.tobytes(), x.name
    print(f"verified: {weights:,} ternary weights are identical; other tensors and metadata match")


if __name__ == "__main__":
    command, source, target = sys.argv[1:]
    with ThreadPoolExecutor(os.cpu_count()) as pool:
        {"repack": repack, "verify": verify}[command](source, target, pool)
