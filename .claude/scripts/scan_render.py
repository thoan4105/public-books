"""Quét site/ tìm markdown render hỏng. Chạy từ gốc repo, sau khi mkdocs build. Không in gì là sạch."""
import re,glob,html
from html.parser import HTMLParser
class P(HTMLParser):
    def __init__(s):super().__init__();s.pre=0;s.code=0;s.art=0;s.buf=[];s.codes=[];s.ps=[]
    def handle_starttag(s,t,a):
        if t=='article':s.art=1
        if t=='pre':s.pre+=1
        if t=='code':s.code+=1;s.codes.append('')
        if t in('p','li','td','h1','h2','h3','h4','tr','ul','ol'):s.ps.append('')
    def handle_endtag(s,t):
        if t=='article':s.art=0
        if t=='pre':s.pre-=1
        if t=='code':s.code-=1
    def handle_data(s,d):
        if not s.art or s.pre:return
        if s.code: s.codes[-1]+=d
        elif s.ps: s.ps[-1]+=d
c={}
def hit(k,p,x):
    c.setdefault(k,[]).append((p[5:-11],x.strip().replace('\n','⏎')[:110]))
for p in glob.glob('site/**/index.html',recursive=True):
    p=p.replace('\\','/')
    q=P();q.feed(open(p,encoding='utf-8').read())
    for x in q.ps:
        if re.search(r'\n\s*([-*+]|\d+\.) ',x):hit('list',p,x)
        if re.search(r'\n\s*\||^\s*\|.*\|',x):hit('table',p,x)
        if '**' in x:hit('bold',p,x)
        if '```' in x:hit('fence',p,x)
        if re.search(r'\]\(',x):hit('link',p,x)
        if re.search(r'\[[ x]\]',x):hit('task',p,x)
    for x in q.codes:
        if '\\|' in x:hit('pipe',p,x)
        if '\n' in x and '```' in x:hit('codefence',p,x)
for k,v in c.items():
    print('==',k,len(v))
    for a in v[:14]:print('  ',a)
