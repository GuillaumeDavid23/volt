#!/usr/bin/env python3
"""Share of fast-road OSM ways carrying the signposting tags the guidance could use, and of
highway=motorway_junction nodes with an exit number (ref). Input: `osmium export -f geojsonseq` of
`osmium tags-filter w/highway=motorway,motorway_link,trunk,trunk_link n/highway=motorway_junction`.
Counts OSM ways (not length). Usage: guidance_osm_coverage.py extract.geojsonseq [...]"""
import json,sys,collections
ways={}; nodes={}
for fn in sys.argv[1:]:
  for l in open(fn):
    l=l.lstrip('\x1e')
    d=json.loads(l); p=d['properties']; g=d['geometry']
    oid=d.get('id') or p.get('@id')
    if g['type']=='Point': nodes[str(p)+str(g['coordinates'])]=(p,g['coordinates'])
    else: ways[str(g['coordinates'][:2])+p.get('highway','')]=p
print('ways',len(ways),'junction nodes',len(nodes))
keys=['destination','destination:ref','junction:ref','destination:lanes','destination:ref:lanes','turn:lanes','destination:symbol','destination:colour','destination:street','lanes','ref']
for hw in ('motorway','motorway_link','trunk','trunk_link'):
  S=[p for p in ways.values() if p.get('highway')==hw]
  c={k:sum(1 for p in S if any(q==k or q.startswith(k+':') and k in('turn:lanes','destination:lanes') and q.split(':')[-1] in('forward','backward') for q in p)) for k in keys}
  print(hw,len(S),' '.join(f"{k}={100*v/len(S):.0f}%" for k,v in c.items()))
N=[p for p,_ in nodes.values()]
print('motorway_junction ref',sum(1 for p in N if p.get('ref')),'/',len(N),'name',sum(1 for p in N if p.get('name')))
