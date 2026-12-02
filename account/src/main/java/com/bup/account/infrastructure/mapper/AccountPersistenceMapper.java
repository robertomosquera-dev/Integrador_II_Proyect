package com.bup.account.infrastructure.mapper;

import com.bup.account.domain.model.Account;
import com.bup.account.infrastructure.persistence.entity.AccountEntity;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;


@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface AccountPersistenceMapper {

    AccountEntity toEntity(Account account);

    Account toDomain(AccountEntity entity);
}
