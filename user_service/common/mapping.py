from pydantic import BaseModel

def update_attributes(
    entity: object,
    model: BaseModel,
) -> None:
    for field, value in model.model_dump(exclude_none=True).items():
        setattr(entity, field, value)