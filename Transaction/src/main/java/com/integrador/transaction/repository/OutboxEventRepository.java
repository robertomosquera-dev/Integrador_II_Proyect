package com.integrador.transaction.repository;
import com.integrador.transaction.entity.OutboxEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, UUID> {}
