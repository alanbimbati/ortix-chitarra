"""Salva i pesi del modello Spleeter in fp16 (metà peso) ma calcola in fp32: la versione fp16 pura va in overflow.

Uso: convert_spleeter.py vocals.onnx uscita.onnx (serve il pacchetto onnx; vocals.onnx viene da
https://github.com/k2-fsa/sherpa-onnx/releases/tag/source-separation-models, sherpa-onnx-spleeter-2stems).
"""
import onnx,sys,numpy as np
from onnx import numpy_helper as nh, helper as h, TensorProto as T
m=onnx.load(sys.argv[1]); g=m.graph; casts=[]; n=0
print('opset',[o.version for o in m.opset_import],'init',len(g.initializer),sorted({x.op_type for x in g.node}))
for i,t in enumerate(list(g.initializer)):
    a=nh.to_array(t)
    if a.dtype!=np.float32 or a.size<1000: continue
    print(t.name,a.shape,abs(a).max())
    b=a.astype(np.float16); assert np.isfinite(b).all()
    name=t.name; g.initializer[i].CopyFrom(nh.from_array(b,name+'_f16')); casts.append(h.make_node('Cast',[name+'_f16'],[name],to=T.FLOAT,name=name+'_cast')); n+=1
nodes=casts+list(g.node); del g.node[:]; g.node.extend(nodes)
onnx.checker.check_model(m); onnx.save(m,sys.argv[2]); print('pesi convertiti',n)
