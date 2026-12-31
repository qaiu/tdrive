import hashlib, secrets, urllib.request, urllib.error
url='https://tdrive-pair.qaiu00.workers.dev/'
key=secrets.token_hex(32)
sid=hashlib.sha256(key.encode()).hexdigest()
def call(op, secret=key, data=b'x'):
    headers={'X-Session':sid,'User-Agent':'TDrive/1.0'}
    if secret: headers['X-Receiver']=secret
    try:
        with urllib.request.urlopen(urllib.request.Request(url+op,data,headers),timeout=15) as r:
            return r.status,r.read()
    except urllib.error.HTTPError as e:
        print(op,e.code,e.read()[:100])
        return e.code,b''
assert call('start')[0]==201
assert call('take')[0]==204
assert call('take','0'*64)[0]==403
blob=secrets.token_bytes(128)
assert call('send',None,blob)[0]==201
assert call('send',None,blob)[0]==409
assert call('take')[1]==blob
assert call('take')[0]==410
print('Relay OK')
