package com.bup.account.application.mapper;

import com.bup.account.application.dto.AccountStatusHistoryResponse;
import com.bup.account.domain.model.AccountStatusHistory;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

import java.util.List;


@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface AccountStatusHistoryDtoMapper {

    AccountStatusHistoryResponse toResponse(AccountStatusHistory history);

    List<AccountStatusHistoryResponse> toResponseList(List<AccountStatusHistory> history);
}
