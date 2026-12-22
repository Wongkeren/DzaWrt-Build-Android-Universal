import struct, sys
def strip(data):
    assert data[:4]==b'\xca\xfe\xba\xbe'
    pos=8
    cp_count=struct.unpack_from('>H',data,pos)[0]; pos+=2
    utf8={}
    i=1
    while i<cp_count:
        tag=data[pos]; pos+=1
        if tag==1:
            ln=struct.unpack_from('>H',data,pos)[0]; pos+=2
            utf8[i]=data[pos:pos+ln].decode('utf-8','replace'); pos+=ln
        elif tag in (7,8,16,19,20): pos+=2
        elif tag in (15,): pos+=3
        elif tag in (3,4,9,10,11,12,17,18): pos+=4
        elif tag in (5,6): pos+=8; i+=1
        else: raise ValueError(f'cp tag {tag}')
        i+=1
    out=bytearray(data[:pos])
    def u2(p): return struct.unpack_from('>H',data,p)[0]
    # access,this,super
    out+=data[pos:pos+6]; pos+=6
    ifc=u2(pos); out+=data[pos:pos+2+2*ifc]; pos+=2+2*ifc
    for section in ('fields','methods'):
        count=u2(pos); out+=data[pos:pos+2]; pos+=2
        for _ in range(count):
            out+=data[pos:pos+6]; pos+=6
            acount=u2(pos); pos+=2
            attrs=[]
            for _ in range(acount):
                name_idx=u2(pos); ln=struct.unpack_from('>I',data,pos+2)[0]
                attrs.append((utf8.get(name_idx), data[pos:pos+6+ln])); pos+=6+ln
            keep=[a for n,a in attrs if n not in ('MethodParameters',)]
            out+=struct.pack('>H',len(keep))
            for a in keep: out+=a
    # class attributes unchanged
    out+=data[pos:]
    return bytes(out)
if __name__=='__main__':
    for path in sys.argv[1:]:
        data=open(path,'rb').read()
        new=strip(data)
        if new!=data: open(path,'wb').write(new); print('stripped',path,len(data),'->',len(new))
