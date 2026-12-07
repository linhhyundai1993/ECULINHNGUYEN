import time,json,urllib.request
from playwright.sync_api import sync_playwright
K='AIzaSyCmZ-QLJuU0p-z38ypGUlNs2aTgHci_8ak'
EM='claude-e2e-xoa-ngay@example.com';PW='kiemtra123456'
def stock(pg):
    pg.click('.tabs button[data-t=stock]');time.sleep(0.3);return pg.inner_text('#list').replace('\n',' | ')[:200]
logs=[]
with sync_playwright() as p:
    b=p.chromium.launch()
    A=b.new_context(viewport={'width':390,'height':844});B=b.new_context(viewport={'width':390,'height':844})
    pa=A.new_page();pb=B.new_page()
    for n,pg in (('A',pa),('B',pb)):
        pg.on('console',lambda m,n=n:logs.append(n+' console: '+m.text));pg.on('pageerror',lambda e,n=n:logs.append(n+' ERR '+str(e)))
        pg.on('requestfailed',lambda r,n=n:logs.append(n+' FAIL '+r.method+' '+r.url[:90]+' '+str(r.failure)))
        pg.on('response',lambda r,n=n:logs.append(n+' '+str(r.status)+' '+r.request.method+' '+r.url.split('?')[0][-60:]) if 'firebase' in r.url or 'googleapis' in r.url else None)
    pa.goto('http://localhost:8000/index.html');pb.goto('http://localhost:8000/index.html');time.sleep(1)
    # A có hàng trước khi đăng nhập
    pa.fill('#fc','0 433 171 1610');pa.fill('#fn','Bec phun');pa.fill('#fq','12');pa.dispatch_event('#fq','input');pa.click('#go');time.sleep(0.3)
    pa.click('#mode');pa.fill('#le',EM);pa.fill('#lp',PW);pa.click('[data-a=up]');time.sleep(5)
    print('A sau tao tk:',pa.inner_text('#mode'),'| loi:',pa.inner_text('#lerr') if pa.is_visible('#lerr') else '-','|',stock(pa))
    pb.click('#mode');pb.fill('#le',EM);pb.fill('#lp',PW);pb.click('[data-a=in]');time.sleep(5)
    print('B sau dang nhap:',pb.inner_text('#mode'),'|',stock(pb))
    pb.click('.tabs button[data-t=out]');pb.fill('#fc','0 433 171 1610');pb.dispatch_event('#fc','change');pb.fill('#fq','2');pb.dispatch_event('#fq','input');pb.click('#go');time.sleep(4)
    print('A sau khi B xuat 2:',pa.inner_text('#mode'),'|',stock(pa))
    pa.click('.tabs button[data-t=in]');pa.fill('#fc','F 00 R J01 692');pa.fill('#fq','4');pa.dispatch_event('#fq','input');pa.click('#go');time.sleep(4)
    print('B sau khi A nhap ma moi:',pb.inner_text('#mode'),'|',stock(pb))
    b.close()
print('\n'.join(logs[:60]))
# xoá tài khoản thử
req=urllib.request.Request('https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key='+K,data=json.dumps({'email':EM,'password':PW,'returnSecureToken':True}).encode(),headers={'Content-Type':'application/json'})
try:
    t=json.load(urllib.request.urlopen(req))
    DB='https://may-chu-kho-hang-default-rtdb.asia-southeast1.firebasedatabase.app'
    urllib.request.urlopen(urllib.request.Request(DB+'/kho/'+t['localId']+'.json?auth='+t['idToken'],method='DELETE'))
    urllib.request.urlopen(urllib.request.Request('https://identitytoolkit.googleapis.com/v1/accounts:delete?key='+K,data=json.dumps({'idToken':t['idToken']}).encode(),headers={'Content-Type':'application/json'}))
    print('da xoa tai khoan thu')
except Exception as e: print('xoa loi',e)
