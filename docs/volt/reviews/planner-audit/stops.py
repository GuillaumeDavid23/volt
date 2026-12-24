import json,sys
d=json.load(open(sys.argv[1]))['results']
sc,route,veh,soc=sys.argv[2],sys.argv[3],sys.argv[4],int(sys.argv[5])
for r in d:
  if r['scenario']==sc and r['route']==route and r['vehicle']==veh and r['soc']==soc:
    if r['status']!='ok': print(r['season'],'X',r['reason']); continue
    c=r['costEur']
    print(f"== {r['season']} {r['distanceKm']:.0f} km, conduite {r['driveS']/3600:.2f} h, recharge {r['chargeS']/60:.0f} min, total {r['totalS']/3600:.2f} h, {r['energyKwh']:.1f} kWh, arrivée {r['arrivalPct']:.1f} % (prudente {r['arrivalPrudentPct']:.1f}), bornes {c.get('paidOnTheWay')} €, énergie {c.get('energyUsed')} €")
    legs=r['legs']
    for i,s in enumerate(r['stops']):
      l=legs[i]
      print(f"  km {s['routeKm']:.0f} (+{l['endKm']-l['startKm']:.0f} km) {s['name'][:38]:38} {s['powerKw']:.0f} kW det{s['detourKm']:.1f} | {s['arrivePct']:.0f}->{s['departPct']:.0f} % (prud {s['arrivePrudentPct']:.0f}) {s['chargeS']/60:.0f} min {s.get('costEur')} €")
    l=legs[-1]; print(f"  arrivée: +{l['endKm']-l['startKm']:.0f} km, {l['socStart']:.0f}->{l['socArrival']:.1f} %")
