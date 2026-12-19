import json,sys
A={(r['scenario'],r['route'],r['vehicle'],r['soc'],r['season']):r for r in json.load(open(sys.argv[1]))['results']}
B={(r['scenario'],r['route'],r['vehicle'],r['soc'],r['season']):r for r in json.load(open(sys.argv[2]))['results']}
VN={'peugeot-e208-2020':'e-208 2020','peugeot-e208-2023':'e-208 2023','hyundai-kona-sx2-48':'Kona 48'}
def cell(r):
    if r['status']!='ok': 
        import re; m=re.search(r'\((\w+)\)',r['reason']); return 'échec '+(m.group(1) if m else '')
    h=r['totalS']/3600; return f"{len(r['stops'])} arr., {r['arrivalPct']:.0f} %, {int(h)} h {round((h-int(h))*60):02d}, {r['costEur']['paidOnTheWay'] or 0:.0f} €"
mode=sys.argv[3]
if mode=='dest':
    print("| Destination | Saison | Véhicule | Moteur actuel | Corrigé (détours revérifiés) |\n|---|---|---|---|---|")
    for sc in ['abbeville','beauvais','saint-valery','lille','paris','royan','annecy']:
        for se in ['summer','winter']:
            for v in VN:
                a=A[(sc,'motorway',v,80,se)]; b=B[(sc,'motorway',v,80,se)]
                print(f"| {sc} | {'été' if se=='summer' else 'hiver'} | {VN[v]} | {cell(a)} | {cell(b)} |")
if mode=='stops':
    sc,v,soc=sys.argv[4],sys.argv[5],int(sys.argv[6])
    for lab,X in (('actuel',A),('corrigé',B)):
        for se in ['summer','winter']:
            r=X[(sc,'motorway',v,soc,se)]
            if r['status']!='ok': print(f"\n**{lab}, {se}** : {r['reason']}"); continue
            h=r['totalS']/3600
            print(f"\n**{lab}, {'été' if se=='summer' else 'hiver'}** : {r['distanceKm']:.0f} km, conduite {r['driveS']/3600:.2f} h, recharge {r['chargeS']/60:.0f} min, porte-à-porte {int(h)} h {round((h-int(h))*60):02d}, {r['energyKwh']:.1f} kWh, arrivée {r['arrivalPct']:.1f} % (prudente {r['arrivalPrudentPct']:.1f} %), payé aux bornes {r['costEur']['paidOnTheWay']:.2f} €\n")
            print("| # | km | Borne (commune IRVE) | Étape | Puissance borne | Moy. utile | Détour estimé | Arrivée → départ | Recharge | Coût |\n|---|---|---|---|---|---|---|---|---|---|")
            legs=r['legs']
            for i,s in enumerate(r['stops']):
                l=legs[i]; eff=(s['storedKwh'])/max(s['chargeS']-300,1)*3600
                print(f"| {i+1} | {l['endKm']:.0f} | {s['name'][:40]} | {l['endKm']-l['startKm']:.0f} km | {s['powerKw']:.0f} kW | {eff:.0f} kW | {s['detourKm']:.1f} km | {s['arrivePct']:.0f} → {s['departPct']:.0f} % | {s['chargeS']/60:.0f} min | {s['costEur'] if s['costEur'] is not None else '?'} € |")
            l=legs[-1]; print(f"| arrivée | {l['endKm']:.0f} | Annecy | {l['endKm']-l['startKm']:.0f} km | | | | {l['socStart']:.0f} → {l['socArrival']:.1f} % | | |")
