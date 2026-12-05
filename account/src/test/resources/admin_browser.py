"""Administrative scenario for the existing WebDriver session owned by swagger_browser.py.
No infrastructure, credentials, JWT, screenshots or page dumps are persisted here.
"""
def exercise_admin(data, root, js, wait, request, phase):
    def fill(selector, value):
        js("const e=document.querySelector(arguments[0]);e.value=arguments[1];e.dispatchEvent(new Event('input',{bubbles:true}));", selector, value)

    def submit(selector):
        js("document.querySelector(arguments[0]).requestSubmit()", selector)

    def login(email, password):
        fill('#email', email);fill('#password', password);submit('#login-form')

    def feedback_contains(selector, text):
        try:
            return wait("return document.querySelector(arguments[0])?.textContent.includes(arguments[1])",selector,text)
        except AssertionError:
            print('Admin diagnostic:', js("return {edits:window.edits,credits:window.credits,editValid:document.querySelector('#edit-form')?.checkValidity(),message:document.querySelector(arguments[0])?.textContent}",selector), flush=True)
            raise

    def find_target():
        phase('search target');fill('#search','90000001');submit('.search-form')
        wait("return document.querySelectorAll('tbody tr').length===1 && !!document.querySelector('[data-user-id=\"'+arguments[0]+'\"]')",data['target'])
        phase('open target detail')
        js("document.querySelector('[data-user-id=\"'+arguments[0]+'\"]').click()",data['target'])
        wait("return !!document.querySelector('#edit-form')")
        phase('load target account products')
        wait("return document.querySelector('#product')?.options.length>1")

    def select_product():
        product = js("const s=document.querySelector('#product');s.value=s.options[1].value;s.dispatchEvent(new Event('change'));return s.value")
        wait("return !document.querySelector('#credit-form button').disabled")
        return product

    request(root+'/url',{'url':data['gateway']+'/admin/'})
    wait("return !!document.querySelector('#login-form')")
    if data['mode']=='admin-compose':
        login(data['email'], data['password'])
        wait("return !!document.querySelector('[data-user-id=\"'+arguments[0]+'\"]')", data['target'])
        js("document.querySelector('[data-user-id=\"'+arguments[0]+'\"]').click()", data['target'])
        wait("return document.querySelector('#product')?.options.length>1")
        phase('select product and wait for a real STOMP observe receipt')
        js(r"""const NativeSocket=window.WebSocket;
            window.WebSocket=class extends NativeSocket {
              constructor(url, protocols) {
                super(url, protocols);
                this.addEventListener('message', ({data}) => {
                  if (this.observeReceipt && data.startsWith('RECEIPT\n') &&
                      data.includes('receipt-id:'+this.observeReceipt+'\n')) window.observingProduct=true;
                  if (data.startsWith('MESSAGE\n')) {
                    const movement=JSON.parse(data.slice(data.indexOf('\n\n')+2, -1)).data;
                    if (movement?.operationType==='SANDBOX_CREDIT') window.liveCredit=movement;
                  }
                });
              }
              send(frame) {
                if (frame.startsWith('SEND\n') && frame.includes('/app/admin/products/observe')) {
                  this.observeReceipt=frame.match(/(?:^|\n)receipt:([^\n]+)/)?.[1];
                }
                super.send(frame);
              }
            };""")
        assert select_product() == data['productId']
        wait("return window.observingProduct===true")
        phase('fund product through the panel and receive the committed movement in the browser')
        fill('#amount', '1000')
        js("window.confirm=()=>true")
        submit('#credit-form')
        feedback_contains('#credit-form .message', 'Abono confirmado')
        wait("return window.liveCredit?.productId===arguments[0]", data['productId'])
        wait("return document.querySelector('#selected-product').textContent.includes('1000.0000') && document.body.textContent.includes('SANDBOX_CREDIT')")
        print('Admin browser: real STOMP subscription, sandbox credit and HTTP balance passed')
        return
    if data['mode']=='admin-disabled':
        phase('disabled login');login(data['email'],data['password']);wait("return !!document.querySelector('#workspace')")
        find_target();select_product();fill('#amount','1')
        js("window.confirm=()=>true")
        phase('disabled sandbox');submit('#credit-form')
        feedback_contains('#credit-form .message','no está disponible')
        assert js("return document.querySelector('#credit-form button').disabled")
        print('Admin disabled sandbox: unavailable explained without a credit')
        return

    phase('incorrect credentials');login(data['email'],'incorrect-password')
    feedback_contains('#login-form .message','Credenciales incorrectas')
    phase('normal account rejected');login(data['userEmail'],data['userPassword'])
    feedback_contains('#login-form .message','Credenciales incorrectas')
    assert js("return !document.querySelector('#workspace')")
    phase('real admin login');login(data['email'],data['password'])
    wait("return document.querySelectorAll('tbody tr').length===20")
    assert js("return document.querySelector('#admin-name').textContent.includes('Prueba')")
    js("document.querySelector('.pagination button:last-child').click()")
    feedback_contains('#page-status','Página 2')
    assert js("return document.querySelectorAll('tbody tr').length===3")
    phase('empty global search');fill('#search','no-such-admin-web-user');submit('.search-form')
    wait("return document.body.textContent.includes('No se encontraron usuarios.')")
    phase('global search and detail');find_target()
    request(root+'/window/rect',{'width':390,'height':844})
    assert js("return document.documentElement.scrollWidth<=window.innerWidth+2")
    request(root+'/window/rect',{'width':1200,'height':900})
    assert js("return !document.querySelector('img') && !window.__adminXss")
    assert js("return !document.querySelector('#edit-form [name=email]') && !document.querySelector('#edit-form [name=mac_address]')")
    # A transport spy observes real requests; no API result is fabricated.
    js("""const observedTarget=arguments[0];window.originalFetch=window.fetch;window.edits=0;window.credits=0;
        window.fetch=async (url,options)=>{
          if(options?.headers?.Authorization)window.lastAuthorization=options.headers.Authorization;
          if(options?.method==='PATCH' && String(url).endsWith('/admins/users/'+observedTarget))window.edits++;
          if(options?.method==='POST' && String(url).endsWith('/credit')){
            window.credits++;const response=await window.originalFetch(url,options);
            if(window.dropCreditResponse){window.dropCreditResponse=false;throw new TypeError('test transport interruption');}
            return response;
          }
          return window.originalFetch(url,options);
        };window.confirmations=[];window.confirm=text=>{window.confirmations.push(text);return true};""",data['target'])
    phase('restricted editing');fill('#names','Nombre <b>Seguro</b>');fill('#phone','12345')
    js("document.querySelector('#edit-form').requestSubmit();document.querySelector('#edit-form').requestSubmit()")
    feedback_contains('#edit-form .message','Datos guardados')
    phase('edit duplicate guard and safe rendering')
    diagnostic=js("return {edits:window.edits, unsafeHeading:!!document.querySelector('h1 b')}")
    print('Edit guard counters:',diagnostic,flush=True)
    assert diagnostic['edits']==1 and not diagnostic['unsafeHeading']
    phase('backend protected fields rejection')
    js("""window.originalFetch('/api/user/admins/users/'+arguments[0],{
        method:'PATCH',headers:{'Content-Type':'application/json','Authorization':window.lastAuthorization},
        body:JSON.stringify({email:'protected@example.com'})}).then(r=>window.protectedStatus=r.status);""",data['target'])
    wait("return window.protectedStatus===422")
    phase('state transition');fill('#new-status','suspended');submit('#status-form')
    feedback_contains('#user-status','suspended')
    assert js("return ![...document.querySelector('#new-status').options].some(o=>o.value==='inactive')")
    phase('real product credit');product=select_product();fill('#amount','1.00001');submit('#credit-form')
    feedback_contains('#credit-form .message','4 decimales')
    assert js("return window.credits===0 && document.querySelector('#amount').value==='1.00001'")
    fill('#amount','12.3456')
    js("document.querySelector('#credit-form').requestSubmit();document.querySelector('#credit-form').requestSubmit()")
    feedback_contains('#credit-form .message','Abono confirmado')
    wait("return !document.querySelector('#credit-form button').disabled")
    assert js("return window.credits===1")
    assert js("return window.confirmations.at(-1).includes(arguments[0]) && window.confirmations.at(-1).includes('Nombre <b>Seguro</b>')",product)
    assert js("return document.querySelector('#selected-product').textContent.includes('12.3456')")
    phase('uncertain credit with real execution');fill('#amount','1.0000');js("window.dropCreditResponse=true");submit('#credit-form')
    feedback_contains('#credit-form .message','puede haberse ejecutado')
    assert js("return document.querySelector('#credit-form button').disabled && window.credits===2")
    submit('#credit-form');assert js("return window.credits===2")
    js("[...document.querySelectorAll('button')].find(b=>b.textContent==='Consultar saldo y movimientos').click()")
    feedback_contains('#selected-product','13.3456')
    wait("return !document.querySelector('#credit-form button').disabled")
    assert js("return window.credits===2 && document.body.textContent.includes('SANDBOX_CREDIT')")
    phase('logout');js("[...document.querySelectorAll('button')].find(b=>b.textContent==='Cerrar sesión').click()")
    wait("return !!document.querySelector('#login-form')")
    assert js("return localStorage.length===0 && sessionStorage.length===0")
    phase('read-only principal');login(data['readonlyEmail'],data['password']);wait("return !!document.querySelector('#workspace')")
    find_target()
    assert js("return document.querySelector('#edit-form button').disabled")
    # Remove only the UI guard; the real backend must enforce permission and return 403.
    js("document.querySelectorAll('#edit-form input,#edit-form button').forEach(e=>e.disabled=false)")
    submit('#edit-form');feedback_contains('#edit-form .message','permiso')
    assert js("return !!document.querySelector('#workspace') && !document.querySelector('#login-form')")
    phase('real expired JWT 401')
    js("""const expired=arguments[0],previous=window.fetch;window.fetch=(url,options)=>{
          options.headers.Authorization='Bearer '+expired;return previous(url,options);};
        [...document.querySelectorAll('button')].find(b=>b.textContent==='Usuarios').click();""",data['expiredToken'])
    wait("return !!document.querySelector('#login-form')")
    feedback_contains('#login-form .message','Inicia sesión')
    phase('reload has no session');request(root+'/refresh',{})
    wait("return !!document.querySelector('#login-form')")
    print('Admin browser: real authentication, pagination/search, safe edit/state, account/credit, duplicate guard, uncertainty, logout, 403 and 401 passed')
