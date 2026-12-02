package com.bup.account.application.mapper;

import com.bup.account.application.dto.ProductMovementResponse;
import com.bup.account.application.dto.ProductMovementDetailResponse;
import com.bup.account.domain.model.ProductMovement;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

import java.util.List;


@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface ProductMovementDtoMapper {

    ProductMovementResponse toResponse(ProductMovement movement);

    List<ProductMovementResponse> toResponseList(List<ProductMovement> movements);

    @Mapping(target = "productId", source = "product.id")
    @Mapping(target = "currency", source = "product.currency")
    ProductMovementDetailResponse toDetailResponse(ProductMovement movement);
}
