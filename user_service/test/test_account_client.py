import json
import pytest
from uuid import UUID
from auth.account_client import provision_account
USER = UUID('00000000-0000-0000-0000-000000000031')

def test_test_key_paths_are_configurable(tmp_path, monkeypatch):
    private = tmp_path / 'test-private.pem'
    public = tmp_path / 'test-public.pem'
    private.write_text('test private')
    public.write_text('test public')
    monkeypatch.setenv('USER_JWT_PRIVATE_KEY_PATH', str(private))
    monkeypatch.setenv('USER_JWT_PUBLIC_KEY_PATH', str(public))
    from security.keys import load_private_key, load_public_key
    assert load_private_key() == 'test private'
    assert load_public_key() == 'test public'

def test_http_client_confirms_account_and_bounds_timeouts(monkeypatch):
    calls = []
    class Socket:
        def settimeout(self, value): calls.append(('read', value))
    class Response:
        status = 200
        def read(self, limit): return json.dumps({'id': str(USER), 'userId': str(USER)}).encode()
    class Connection:
        def __init__(self, host, port, timeout): calls.append(('connect',timeout)); self.sock=Socket()
        def request(self, method,path,body,headers): calls.append((method,path,json.loads(body),headers))
        def getresponse(self): return Response()
        def close(self): pass
    monkeypatch.setenv('ACCOUNT_BASE_URL','http://account.test:8082')
    monkeypatch.setenv('ACCOUNT_INTERNAL_TOKEN','test-only-internal')
    monkeypatch.setattr('auth.account_client.HTTPConnection',Connection)
    assert provision_account(USER,'Nombre Apellido','owner@example.test') == 'READY'
    assert calls[0] == ('connect',2.0)
    assert calls[1][:3] == ('PUT',f'/internal/accounts/{USER}',{'ownerFullName':'Nombre Apellido','email':'owner@example.test'})
    assert calls[1][3]['X-Internal-Token'] == 'test-only-internal'
    assert calls[2] == ('read',5.0)

def test_unavailable_account_returns_pending_without_retry(monkeypatch):
    attempts=[]
    monkeypatch.setenv('ACCOUNT_BASE_URL','http://account.test:8082')
    monkeypatch.setenv('ACCOUNT_INTERNAL_TOKEN','test-only-internal')
    class Connection:
        def __init__(self,*args,**kwargs): attempts.append(1); raise ConnectionError('offline')
    monkeypatch.setattr('auth.account_client.HTTPConnection',Connection)
    assert provision_account(USER,'Nombre','owner@example.test') == 'PENDING'
    assert attempts == [1]


@pytest.mark.parametrize('payload', [{'id': 123, 'userId': str(USER)}, [], None, {'id': str(USER), 'userId': 'other'}])
def test_unconfirmed_response_returns_pending(monkeypatch, payload):
    class Socket:
        def settimeout(self, value): pass
    class Response:
        status = 200
        def read(self, limit): return json.dumps(payload).encode()
    class Connection:
        def __init__(self, *args, **kwargs): self.sock = Socket()
        def request(self, *args): pass
        def getresponse(self): return Response()
        def close(self): pass
    monkeypatch.setenv('ACCOUNT_BASE_URL', 'http://account.test:8082')
    monkeypatch.setenv('ACCOUNT_INTERNAL_TOKEN', 'test-only-internal')
    monkeypatch.setattr('auth.account_client.HTTPConnection', Connection)
    assert provision_account(USER, 'Nombre', 'owner@example.test') == 'PENDING'


@pytest.mark.parametrize('value', ['nan', 'inf', '0', '-1', 'invalid'])
def test_invalid_timeout_configuration_does_not_attempt_http(monkeypatch, value):
    monkeypatch.setenv('ACCOUNT_BASE_URL', 'http://account.test:8082')
    monkeypatch.setenv('ACCOUNT_INTERNAL_TOKEN', 'test-only-internal')
    monkeypatch.setenv('ACCOUNT_READ_TIMEOUT_SECONDS', value)
    def unexpected_connection(*args, **kwargs):
        pytest.fail('Invalid timeout must fail closed before opening a connection')
    monkeypatch.setattr('auth.account_client.HTTPConnection', unexpected_connection)
    assert provision_account(USER, 'Nombre', 'owner@example.test') == 'PENDING'
