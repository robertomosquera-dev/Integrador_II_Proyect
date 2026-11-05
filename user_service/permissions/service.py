from .models import PermissionEntity
from .repository import PermissionRepository


class PermissionService:
    def __init__(self, repository: PermissionRepository):
        self.repository = repository

    def get_by_name(self, name: str) -> PermissionEntity:
        entity = self.repository.find_by_name(name)
        if entity is None:
            raise ValueError("El permiso no existe")
        return entity

    def get_all(self,names:list[str]) -> list[PermissionEntity]:
        entities = self.repository.find_by_names(names)
        return entities