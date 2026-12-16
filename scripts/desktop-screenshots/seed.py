import json, sys, os, time, random
d = sys.argv[1]; os.makedirs(d, exist_ok=True)
random.seed(7)
now = int(time.time()*1000); H = 3600*1000; D = 24*H
T = lambda i,t,a,al,m=200: {"id":f"t{i}","title":t,"artists":[a],"album":al,"durationMs":m*1000}
pool = [("Take It Easy","Eagles","Eagles"),("Born to Run","Bruce Springsteen","Born to Run"),("Go Your Own Way","Fleetwood Mac","Rumours"),
("Radio Ga Ga","Queen","The Works"),("Mr. Blue Sky","Electric Light Orchestra","Out of the Blue"),("Africa","Toto","Toto IV"),
("Dreams","Fleetwood Mac","Rumours"),("Under Pressure","Queen","Hot Space"),("Hotel California","Eagles","Hotel California"),
("Everlong","Foo Fighters","The Colour and the Shape"),("Heroes","David Bowie","Heroes"),("Time","Pink Floyd","The Dark Side of the Moon"),
("Karma Police","Radiohead","OK Computer"),("Nightcall","Kavinsky","OutRun"),("Blinding Lights","The Weeknd","After Hours"),
("Get Lucky","Daft Punk","Random Access Memories"),("Midnight City","M83","Hurry Up, We're Dreaming"),("Genesis","Justice","Cross"),
("Do I Wanna Know?","Arctic Monkeys","AM"),("Redbone","Childish Gambino","Awaken, My Love!")]
tr = [T(i,*p) for i,p in enumerate(pool)]
def P(prov,name,pid=None): return {"provider":prov,"playlistId":pid or name.lower().replace(' ','-'),"playlistName":name}
jobs=[
 dict(id="j1",name="Road trip",source=P("spotify","Road Trip Classics"),target=P("subsonic","Road Trip Classics"),schedule="DAILY",favorite=True,color="#2a9d8f",lastRunEpoch=now-5*H),
 dict(id="j2",name="Focus",source=P("tidal","Deep Focus"),target=P("spotify","Focus"),schedule="DAILY",lastRunEpoch=now-5*H),
 dict(id="j3",name="Liked songs",source=P("spotify","Liked Songs","__liked__"),target=P("jellyfin","Liked from Spotify"),schedule="HOURLY",lastRunEpoch=now-2*H),
 dict(id="j4",name="Discover Weekly archive",source=P("spotify","Discover Weekly"),target=P("deezer","Discover Weekly archive"),schedule="WEEKLY",archive=True,lastRunEpoch=now-3*D),
 dict(id="j5",name="Workout",source=P("deezer","Workout 150 BPM"),target=P("plex","Workout"),schedule="EVERY_6H",lastRunEpoch=now-4*H),
 dict(id="j6",name="Loved tracks",source=P("lastfm","Loved tracks","__liked__"),target=P("listenbrainz","Loved tracks","__liked__"),schedule="DAILY",lastRunEpoch=now-9*H),
 dict(id="j7",name="Radio Paradise",source=P("radio","Radio Paradise","radio"),target=P("csv","Radio Paradise songs","Radio Paradise songs"),schedule="HOURLY",lastRunEpoch=now,
   radio=dict(station="Radio Paradise",stream="https://stream.radioparadise.com/mp3-128",days=[1,2,3,4,5],startMinute=480,endMinute=1080)),
]
reports=[]; rid=0
for k in range(14):
  for j in jobs:
    if j["schedule"]=="WEEKLY" and k%7: continue
    rid+=1
    a=random.randint(0,8) if k<13 else 3
    added=random.sample(tr,min(a,len(tr)))
    unm=[]
    if k==0 and j["id"] in("j1","j2","j5"):
        unm=[T(100+rid,"Sunset Drive (Live in Tokyo)","Maya Sol","Live"),T(200+rid,"Midnight Run (Remix)","Neon Coast","Singles")]
    rv=[]
    if k==0 and j["id"]=="j1":
        rv=[{"source":tr[3],"chosen":T(300,"Radio Ga Ga (Remastered 2011)","Queen","The Works",348),"score":0.74}]
    reports.append(dict(id=f"r{rid}",jobId=j["id"],jobName=j["name"],startedEpoch=now-k*D-random.randint(1,10)*H,durationMs=random.randint(9,40)*1000,
      sourceCount=random.randint(40,120),targetCount=random.randint(40,120),added=len(added),addedTracks=added,
      unmatched=[t["title"] for t in unm],unmatchedTracks=unm,reviewTracks=rv))
reports.sort(key=lambda r:-r["startedEpoch"])
last={}
for r in reports: last.setdefault(r["jobId"],r["id"])
for j in jobs: j["lastReportId"]=last[j["id"]]; j["createdEpoch"]=now-20*D
json.dump({"jobs":jobs,"reports":reports,"droppedAdded":120,"settings":{"connectors":["spotify","tidal","subsonic","jellyfin","deezer","plex","lastfm","listenbrainz","youtube","csv","radio"],"connectorsInit":True}},open(f"{d}/store.json","w"))
tok={s:{"accessToken":"demo","userId":"demo","userName":"demo","expiresAt":0} for s in ["spotify","tidal","subsonic","jellyfin","deezer","plex","lastfm","listenbrainz","youtube"]}
json.dump(tok,open(f"{d}/tokens.json","w"))
