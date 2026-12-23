import sys,zipfile,hashlib
a,b=[zipfile.ZipFile(p) for p in sys.argv[1:3]]
A,B=[[(i.filename,i.CRC,i.file_size) for i in z.infolist()] for z in(a,b)]
print('order same',[x[0] for x in A]==[x[0] for x in B],len(A),len(B))
da={x[0]:x for x in A};db={x[0]:x for x in B}
for n in sorted(set(da)|set(db)):
    if da.get(n)!=db.get(n): print('DIFF',da.get(n),db.get(n))
