package com.bup.account.infrastructure.mapper;

import com.bup.account.domain.model.ProductMovement;
import com.bup.account.infrastructure.persistence.entity.ProductMovementEntity;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;


@Mapper(
        componentModel = "spring",
        unmappedTargetPolicy = ReportingPolicy.IGNORE,
        uses = ProductPersistenceMapper.class
)
public interface ProductMovementPersistenceMapper {

    ProductMovementEntity toEntity(ProductMovement movement);

    ProductMovement toDomain(ProductMovementEntity entity);
}
