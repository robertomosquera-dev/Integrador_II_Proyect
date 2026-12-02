package com.bup.account.infrastructure.mapper;

import com.bup.account.domain.model.Product;
import com.bup.account.infrastructure.persistence.entity.ProductEntity;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

import java.util.List;

/**
 * Traduce el producto entre el dominio y la entidad JPA. Delega la Account asociada en
 * {@link AccountPersistenceMapper} para no duplicar ese mapeo.
 */
@Mapper(
        componentModel = "spring",
        unmappedTargetPolicy = ReportingPolicy.IGNORE,
        uses = AccountPersistenceMapper.class
)
public interface ProductPersistenceMapper {

    ProductEntity toEntity(Product product);

    Product toDomain(ProductEntity entity);

    List<Product> toDomainList(List<ProductEntity> entities);
}
