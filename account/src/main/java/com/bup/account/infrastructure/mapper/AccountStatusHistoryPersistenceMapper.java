package com.bup.account.infrastructure.mapper;

import com.bup.account.domain.model.AccountStatusHistory;
import com.bup.account.infrastructure.persistence.entity.AccountStatusHistoryEntity;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

import java.util.List;

/**
 * Traduce el historial entre el dominio y la entidad JPA. Delega la Account asociada en
 * {@link AccountPersistenceMapper} para no duplicar ese mapeo.
 */
@Mapper(
        componentModel = "spring",
        unmappedTargetPolicy = ReportingPolicy.IGNORE,
        uses = AccountPersistenceMapper.class
)
public interface AccountStatusHistoryPersistenceMapper {

    AccountStatusHistoryEntity toEntity(AccountStatusHistory history);

    AccountStatusHistory toDomain(AccountStatusHistoryEntity entity);

    List<AccountStatusHistory> toDomainList(List<AccountStatusHistoryEntity> entities);
}
