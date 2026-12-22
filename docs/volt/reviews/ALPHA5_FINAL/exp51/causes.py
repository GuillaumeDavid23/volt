import csv,collections,sys
rows=collections.OrderedDict()
for r in csv.reader(open(sys.argv[1]),delimiter='\t'):
    if not r or not r[0].startswith('F') or len(r)<16: continue
    rows.setdefault(r[0],[]).append(r)
# r: 0 id 1 query 2 prefix 3 first 4 full 5 rank 6 top 7 tkey 8 ttype 9 tdu 10 tde 11 same 12 ekey 13 etype 14 edu 15 ede
def cls(q,p,r):
    tkey,ttype,tdu,tde,same=r[7],r[8],r[9],r[10],int(r[11])
    ek=r[12]; et=r[13]
    whole = len(p)==len(q) or q[len(p)]==' '
    cause=[]
    if ttype.startswith('place-') : cause.append('commune/lieu-dit en tête')
    elif same>=2: cause.append('doublon même nom dans le top 5')
    elif tkey.startswith('p:') and ek.startswith('f:') or tkey.startswith('f:') and ek.startswith('p:'): cause.append('fusion cartes/Places (sources différentes)')
    elif tde!='-' and float(tde)>5000 and r[6].split(',')[0].lower()==q.split(',')[0].lower(): cause.append('homonyme lointain')
    elif tde!='-' and float(tde)<=500: cause.append('autre lieu au même endroit')
    elif tdu!='-' and edu!='-' and float(tdu)<float(edu): cause.append('plus proche de la personne')
    else: cause.append('autre (classement)')
    return ('mot entier' if whole else 'milieu de mot'), cause[0]
c=collections.Counter(); ex=collections.defaultdict(list); endq=collections.Counter(); qlost=0
for k,rs in rows.items():
    ranks=[x[5] for x in rs]
    if '1' not in ranks: continue
    i0=ranks.index('1'); lost=False
    for r in rs[i0+1:]:
        if r[5]=='1': continue
        lost=True
        global edu
        edu=r[14]
        key=cls(r[1],r[2],r)
        c[key]+=1
        if len(ex[key])<4: ex[key].append((r[2],r[6][:50],r[5]))
    if lost: qlost+=1
    if ranks[-1]!='1':
        edu=rs[-1][14]; endq[cls(rs[-1][1],rs[-1][2],rs[-1])[1]]+=1
print('requêtes ayant eu la bonne tête', sum(1 for rs in rows.values() if '1' in [x[5] for x in rs]), 'la perdant ensuite', qlost)
for k,v in sorted(c.items(), key=lambda x:-x[1]): print(v,k, ex[k])
print('fin hors tête :', dict(endq))
