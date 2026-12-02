package com.bup.account.application.mapper;

import com.bup.account.application.dto.ProductMovementResponse;
import com.bup.account.domain.model.ProductMovement;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

import java.util.List;


@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface ProductMovementDtoMapper {

    ProductMovementResponse toResponse(ProductMovement movement);

    List<ProductMovementResponse> toResponseList(List<ProductMovement> movements);
}
