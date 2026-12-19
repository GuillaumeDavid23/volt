import json,sys
d=json.load(open(sys.argv[1]))['results']
sc,route,veh,soc,season=sys.argv[2],sys.argv[3],sys.argv[4],int(sys.argv[5]),sys.argv[6]
for r in d:
  if (r['scenario'],r['route'],r['vehicle'],r['soc'],r['season'])==(sc,route,veh,soc,season) and r['status']=='ok':
    names=[f"{s['name'][:18]}@{s['routeKm']:.0f}" for s in r['stops']]
    print("arrêts:", "; ".join(f"{i}={n}" for i,n in enumerate(names)))
    rows=[x for x in r['subsets'] if x['prefs']=='configured' and x['feasible']]
    rows.sort(key=lambda x:x['chargeS'])
    print(f"{'garde':18} {'ok':3} {'recharge':>8} {'total':>6} {'arrivée':>7} {'min':>5} {'maxCh':>5} {'coût~':>6}")
    for x in rows[:14]:
        tot=(r['driveS']+x['chargeS'])/3600
        print(f"{str(x['keep']):18} {'oui' if x['comfortable'] else 'juste':5} {x['chargeS']/60:6.0f} m {tot:5.2f}h {x['arrival']:6.1f} {x['minArrival']:5.1f} {x['maxChargeTo']:5.0f} {x['costApproxEur']:6.1f}")
    bad=[x for x in r['subsets'] if x['prefs']=='configured' and not x['feasible']]
    print("infaisables:",len(bad),"sur",len([x for x in r['subsets'] if x['prefs']=='configured']))
