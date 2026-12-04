from uuid import uuid4
from security.tokens import create_access_token
from test.provider.admin_web_data import user_data


def headers(kind='admin', permissions=None):
    return {'Authorization': 'Bearer '+create_access_token(uuid4(), kind, 'Admin Test',
            ['admins.read','users.status.manage'] if permissions is None else permissions)}


def test_pagination_search_and_authorization(auth_client, db_session):
    users=[user_data(i) for i in range(1,24)]
    db_session.add_all(users); db_session.flush()
    response=auth_client.get('/admins/users?page=0&size=20',headers=headers())
    assert response.status_code==200
    page=response.json()
    assert page['totalElements']>=23 and len(page['content'])==20
    second=auth_client.get('/admins/users?page=1&size=20',headers=headers()).json()
    assert not ({u['id'] for u in page['content']} & {u['id'] for u in second['content']})
    found=auth_client.get('/admins/users',params={'q':users[-1].email},headers=headers()).json()
    assert found['totalElements']==1 and found['content'][0]['id']==str(users[-1].id)
    assert auth_client.get('/admins/users?size=101',headers=headers()).status_code==422
    assert auth_client.get('/admins/users?page=-1',headers=headers()).status_code==422
    assert auth_client.get('/admins/users',headers=headers('user')).status_code==403
    assert auth_client.get('/admins/users',headers=headers(permissions=[])).status_code==403
    assert auth_client.get('/admins/users').status_code==401


def test_detail_edit_whitelist_and_states(auth_client,db_session):
    user=user_data(40); db_session.add(user); db_session.flush()
    path='/admins/users/'+str(user.id)
    assert auth_client.get(path,headers=headers()).json()['email']==user.email
    updated=auth_client.patch(path,json={'names':'Nuevo','surnames':'Apellido','phone':'12345'},headers=headers())
    assert updated.status_code==200 and updated.json()['names']=='Nuevo'
    for protected in ['email','document','password','mac_address','status']:
        assert auth_client.patch(path,json={protected:'blocked'},headers=headers()).status_code==422
    assert auth_client.patch(path,json={'names':'   '},headers=headers()).status_code==422
    assert auth_client.patch(path,json={'phone':'123'},headers=headers(permissions=['admins.read'])).status_code==403
    assert auth_client.patch(path+'/change-status?new_status=suspended',headers=headers()).status_code==204
    assert auth_client.get(path,headers=headers()).json()['status']=='suspended'
    assert auth_client.patch(path+'/change-status?new_status=inactive',headers=headers()).status_code==409
    assert auth_client.get('/admins/users/'+str(uuid4()),headers=headers()).status_code==404
