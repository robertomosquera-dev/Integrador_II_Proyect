package com.bup.account.application.mapper;

import com.bup.account.application.dto.AccountResponse;
import com.bup.account.domain.model.Account;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;


@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface AccountDtoMapper {

    AccountResponse toResponse(Account account);
}
