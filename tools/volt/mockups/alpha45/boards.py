from PIL import Image, ImageDraw, ImageFont
F=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf',22); f=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf',16)
c4='/tmp/c4/shots/'; c3='/tmp/c3/shots/'; m='/tmp/mock/out/'; O='/mnt/project-files/alpha45/planches/'
pairs=[("Accueil",c4+'29-A2-after-recents-launcher.png',m+'s01.png'),("Amiens 30 %",c4+'03-A5-amiens30.png',m+'s06.png'),("Royan replié",c4+'13-royan96.png',m+'s08.png'),("Royan déplié",c4+'14-royan96-stops.png',m+'s10.png'),("Borne",c4+'15-vivy-detail.png',m+'s12.png'),("Guidage",c3+'17-nav-royan.png',m+'s13.png')]
W=330
def fit(p,w):
    im=Image.open(p).convert('RGB'); return im.resize((w,int(im.height*w/im.width)))
cols=[]
for t,a,b in pairs:
    A=fit(a,W); B=fit(b,W)
    if B.height>A.height+60: B=B.crop((0,B.height-A.height-60,W,B.height))
    cols.append((t,A,B))
H=40+max(c[1].height for c in cols)+40+max(c[2].height for c in cols)+40
s=Image.new('RGB',(len(cols)*(W+20)+20,H+40),(235,238,243)); d=ImageDraw.Draw(s)
d.text((20,8),"AVANT : captures émulateur campagnes 3-4 (b81e5a20 / candidate 3), locale anglaise",font=F,fill=(140,30,30))
yB=60+max(c[1].height for c in cols)+10
d.text((20,yB),"APRÈS : maquettes Alpha 4.5 (direction A), mêmes données, rendu HTML, pas l'app",font=F,fill=(10,80,170))
for i,(t,A,B) in enumerate(cols):
    x=20+i*(W+20); d.text((x,38),t,font=f,fill=(0,0,0)); s.paste(A,(x,58)); s.paste(B,(x,yB+30))
s.save(O+'planche-avant-apres.png')
def board(name,files,title,w=330,per=6):
    ims=[fit(p,w) for p in files]; rows=(len(ims)+per-1)//per; Hm=max(i.height for i in ims)
    s=Image.new('RGB',(per*(w+16)+16,50+rows*(Hm+16)),(235,238,243)); d=ImageDraw.Draw(s); d.text((16,12),title,font=F,fill=(0,0,0))
    for k,im in enumerate(ims): s.paste(im,(16+(k%per)*(w+16),50+(k//per)*(Hm+16)))
    s.save(O+name)
board('planche-jour-nuit.png',[m+'s01.png',m+'s02.png',m+'s04.png',m+'s05.png',m+'s13.png',m+'s14.png'],"Jour / nuit : accueil, préparation, guidage (maquettes)")
board('planche-A-contre-B.png',[m+'s06.png',m+'s07.png',m+'s08.png',m+'s11.png'],"Direction A (retenue) contre B, mêmes données Amiens 30 % et Royan",per=4)
board('planche-parcours.png',[m+'s03.png',m+'s09.png',m+'s10.png',m+'s12.png',m+'s15.png',m+'s16.png'],"Parcours : recherche, variantes, chronologie, borne, recharge, arrivée")
board('planche-paysage.png',[m+'s17.png',m+'s18.png'],"Paysage 915 × 412 dp : préparation et guidage",w=700,per=2)
print('ok')
