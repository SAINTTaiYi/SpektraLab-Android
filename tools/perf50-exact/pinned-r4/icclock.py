# Compare the complete JPEG, allowing only the ICC creation datetime of one validated ICC header.
import sys,struct,hashlib,datetime
from pathlib import Path
from PIL import Image
def load(p):
 a=bytearray(p.read_bytes());i=2;pos=None;assert a[:2]==b'\xff\xd8'
 while i<len(a):
  assert a[i]==255;m=a[i+1];end=i+2+int.from_bytes(a[i+2:i+4],'big');assert end<=len(a)
  if m==0xe2 and a[i+4:i+16]==b'ICC_PROFILE\0':
   assert pos is None and a[i+16:i+18]==b'\x01\x01';h=i+18;assert a[h+36:h+40]==b'acsp' and int.from_bytes(a[h:h+4],'big')==end-h;pos=h+24;stamp=datetime.datetime(*struct.unpack_from('>6H',a,pos));a[pos:pos+12]=bytes(12)
  if m==0xda:break
  i=end
 assert pos is not None;return a,pos,stamp
ref=Path(sys.argv[1]);r,off,_=load(ref)
for v in sys.argv[2:]:
 p=Path(v);a,x,st=load(p);assert x==off and a==r and Image.open(p).size==(8192,6144);print(p.name,'EXACT except ICC date at',x,'length',len(a),'sha256 masked',hashlib.sha256(a).hexdigest())
