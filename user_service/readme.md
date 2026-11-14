Estos son los permisos que **declaré en las rutas**; todavía debes crearlos y asignarlos en la base de datos.

| Rol | Permisos |
|---|---|
| USER | `users.read`, `users.update`, `users.status.update` |
| ADMIN | `admins.create`, `admins.read`, `admins.update`, `users.status.manage`, `permissions.read` |

El registro y el login de usuario son públicos, por lo que no requieren permiso.