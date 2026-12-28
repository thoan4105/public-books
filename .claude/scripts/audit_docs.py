"""Đếm số từ, link nguồn, code block và tên công ty trong từng bài. Chạy từ gốc repo."""
import re,glob,os
os.chdir('docs')
C=r'Netflix|Uber|LinkedIn|Shopify|GitHub|GitLab|Cloudflare|Discord|Slack|Stripe|Airbnb|Amazon|Google|Meta|Facebook|Twitter|Pinterest|Notion|Figma|Datadog|Instagram|Zalando|Monzo|Wix|Segment|Grab|Shopee|Zalo|MoMo|Tiki|Heroku|Reddit|Roblox|Knight Capital|Jepsen|Zerodha|Trendyol|Allegro|DoorDash|Dropbox|Spotify|Booking'
for d in sorted(os.listdir('.')):
    if not os.path.isdir(d):continue
    print('\n##',d)
    for p in sorted(glob.glob(d+'/**/*.md',recursive=True)):
        t=open(p,encoding='utf-8').read()
        n=re.sub(r'https?://\S+','',t)
        f=re.findall(r'\b('+C+r')\b',n); u=len(set(re.findall(r'https?://[^\s)>]+',t)))
        s={k:f.count(k) for k in dict.fromkeys(f)}
        print(f"{p[len(d)+1:]:58} w={len(t.split()):5} url={u:3} code={t.count('```')//2:2} {s or ''}")
