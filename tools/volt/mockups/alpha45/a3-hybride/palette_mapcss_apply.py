# Applies the A3 hybride palette to the vehicle MapCSS styles (scratch study, not product).
import re, sys
root = sys.argv[1]
NIGHT = {
 'background':'#142033','water':'#16395A','water_bad':'#143452','water_intermittent':'#132E48','river':'#3F86B8',
 'forest':'#16291F','green0':'#152620','green1':'#162821','green2':'#172A22','green3':'#182C23','green4':'#192E24','green5':'#1A3025','green6':'#1E3429',
 'leisure':'#17262A','industrial':'#18233A','parking':'#1A2538','parking_l':'#1C283B','farmland':'#16231F','farmyard':'#18251F',
 'building0':'#1E2B40','building1':'#223048','building_border0':'#2C3B56',
 'trunk0':'#9DB0CC','trunk1':'#97AAC6','primary0':'#8496B3','primary1':'#8193B0','primary2':'#7E90AD','secondary0':'#6E809E',
 'residential':'#56667F','unclassified':'#526179','pedestrian':'#44526A','footway':'#3E4B61','track':'#4A5468','path':'#56607A',
 'casing_road':'#0E1726','bridge_background':'#142033','bridge_casing':'#3A4A66',
 'label_dark':'#EEF3F9','label_medium':'#DCE4EE','label_light':'#B9C5D4','label_halo_medium':'#0E1726','label_halo_light':'#0E1726',
 'city_label':'#E6EDF5','district_label':'#A7B4C6','housenumber':'#A7B4C6','poi_label':'#B4C0D0','water_label':'#7FB6DA','park_label':'#8DBB9F','halo_park_label':'#0E1726',
 'border_country':'#6A7A93','border_region':'#4E5D75',
}
DAY = {
 'trunk0':'#B7CDEA','trunk1':'#BCD1EC','primary0':'#D3E1F2','primary1':'#D8E4F3','primary2':'#DCE7F4','secondary0':'#F3F7FC','residential':'#FFFFFF','unclassified':'#FFFFFF',
 'background':'#EEF1F6','water':'#A8D0EA','forest':'#C6D8C2','park':'#D4E4D0','building0':'#DDE2EA','building1':'#D6DCE5','building_border0':'#C3CAD6',
 'casing_road':'#BDC7D5','bridge_casing':'#8E9AAE',
 'label_dark':'#18243A','label_medium':'#26334A','label_light':'#3A475E','label_halo_medium':'#F4F6FA','label_halo_light':'#FFFFFF',
 'city_label':'#2B3850','poi_label':'#3A475E',
}
ROUTE = {
 'dark': {'Route':'#22D3FF','RouteOutline':'#04121F','Arrow3D':'#22D3FF','RoutePreview':'#9FB4CF'},
 'light':{'Route':'#0A72E8','RouteOutline':'#0B1D3A','Arrow3D':'#0A72E8','RoutePreview':'#5B6B82'},
}
for theme, pal in (('dark',NIGHT),('light',DAY)):
    p=f'{root}/styles/vehicle/{theme}/colors.mapcss'; s=open(p).read()
    for k,v in pal.items():
        s,n=re.subn(rf'(@{k}:\s*)#[0-9A-Fa-f]{{6}}', rf'\g<1>{v}', s)
        if n==0: print('missing',theme,k)
    open(p,'w').write(s)
    p=f'{root}/styles/vehicle/{theme}/style.mapcss'; s=open(p).read()
    for k,v in ROUTE[theme].items():
        s,n=re.subn(rf'(\n\s*{k}-color:\s*)#[0-9A-Fa-f]{{6}}', rf'\g<1>{v}', s); 
        if n==0: print('missing route',theme,k)
    open(p,'w').write(s)
print('ok')
