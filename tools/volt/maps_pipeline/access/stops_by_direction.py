#!/usr/bin/env python3
# Round-trip detour of each stop from each carriageway (reach/back/base jsonl of volt_routing_bench --reach).
import json,csv,collections
G=json.load(open('groups.json'))
R=list(csv.DictReader(open('/mnt/project-files/places/alertes-trajet/arrets_A16_A1_A26.tsv'),delimiter='\t'))
L=lambda fn:{(d:=json.loads(l))['id']:d for l in open(fn)}
go,back,base=L('reach.jsonl'),L('back.jsonl'),L('base.jsonl')
rows=[]; cnt=collections.Counter(); ax=collections.Counter()
def cl(t): return 'direct' if t<=120 else 'court' if t<=360 else 'long'
for g,v in G.items():
  for i in v['rows']:
    r=R[i]; res=[]
    for j,c in enumerate(v['carriageways']):
      k=f"r{i}-{j}"; a=go.get(k); b=back.get(k); z=base.get(f"{g}|{j}")
      if not(a and b and z) or a['status']!='Ok' or b['status']!='Ok' or z['status']!='Ok':
        res.append((j,c['bearing'],c['ref'],'non_calcule',None,None,None)); continue
      dm=a['length_m']+b['length_m']-z['length_m']; dt=a['time_s']+b['time_s']-z['time_s']
      proj=a.get('arrivals',[{}])[0].get('proj')
      res.append((j,c['bearing'],c['ref'],cl(dt),round(dm),round(dt),proj))
    lab='pas_de_chaussee' if not v['carriageways'] else '+'.join(sorted(x[3] for x in res)) + ('' if len(res)==2 else '+une_seule_chaussee')
    cnt[lab]+=1; ax[(r['axis'],lab=='pas_de_chaussee' or 'non_calcule' in lab)]+=1
    for x in res or [(None,None,None,'pas_de_chaussee',None,None,None)]:
      rows.append([r['axis'],r['group'],r['kind'],r['source_id'],r['lat'],r['lon'],r['name'],'' if x[0] is None else x[0],x[1] or '',x[2] or '',x[3],'' if x[4] is None else x[4],'' if x[5] is None else x[5],f"{x[6][0]:.6f},{x[6][1]:.6f}" if x[6] else ''])
for k,v in cnt.most_common(): print(v,k)
print(sorted(ax.items()))
with open('acces_par_sens_A16_A1_A26.tsv','w') as f:
  f.write("# Accès par sens, cartes VoltNav 261218 (cloud), 22/12 (v2 : Aisne ajoutée à l'extrait d'autoroutes). Pour chaque arrêt et chaque chaussée proche (cap = sens de circulation) :\n# detour = L(amont 2,5 km -> arrêt) + L(arrêt -> aval 2,5 km) - L(amont -> aval), en m et s. classe : direct <= 2 min, court <= 6 min, long > 6 min.\n# access_point = arrivée de l'itinéraire sur le graphe. Diagnostic routier, pas une vérification sur le terrain.\n")
  f.write('axis\tgroup\tkind\tsource_id\tlat\tlon\tname\tcarriageway\tbearing\tref\tclass\tdetour_m\tdetour_s\taccess_point\n')
  for x in rows: f.write('\t'.join(map(str,x))+'\n')
print(len(rows))
