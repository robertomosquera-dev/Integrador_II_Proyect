package com.bup.notification.repository;

import com.bup.notification.dto.PersonalNotification;
import com.bup.notification.dto.PersonalNotificationPage;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class PersonalInboxRepository {
    private final JdbcTemplate jdbc;
    private static final String FIELDS = "id,type,title,message,operation_id,product_id,created_at,read_at";

    public PersonalInboxRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean insert(UUID owner, String logicalKey, PersonalNotification notice) {
        return jdbc.update("""
                INSERT INTO user_notification(id,user_id,logical_key,type,title,message,operation_id,product_id,created_at)
                VALUES (?,?,?,?,?,?,?,?,?)
                ON CONFLICT (logical_key) DO NOTHING
                """, notice.id(), owner, logicalKey, notice.type().name(), notice.title(), notice.message(),
                notice.operationId(), notice.productId(), notice.createdAt().atOffset(ZoneOffset.UTC)) == 1;
    }

    public PersonalNotificationPage page(UUID owner, int page, int size) {
        var rows = jdbc.query("SELECT " + FIELDS + """
                 FROM user_notification WHERE user_id=?
                 ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?
                """, this::notice, owner, size, (long) page * size);
        long total = jdbc.queryForObject("SELECT count(*) FROM user_notification WHERE user_id=?", Long.class, owner);
        return new PersonalNotificationPage(rows, page, size, total, (total + size - 1) / size);
    }

    public Optional<PersonalNotification> markRead(UUID owner, UUID id) {
        return jdbc.query("""
                UPDATE user_notification SET read_at=COALESCE(read_at,now()) WHERE user_id=? AND id=?
                RETURNING
                """ + FIELDS, this::notice, owner, id).stream().findFirst();
    }

    private PersonalNotification notice(ResultSet row, int index) throws SQLException {
        OffsetDateTime read = row.getObject("read_at", OffsetDateTime.class);
        return new PersonalNotification(row.getObject("id", UUID.class),
                PersonalNotification.Type.valueOf(row.getString("type")), row.getString("title"),
                row.getString("message"), row.getObject("operation_id", UUID.class), row.getObject("product_id", UUID.class),
                row.getObject("created_at", OffsetDateTime.class).toInstant(), read == null ? null : read.toInstant());
    }
}
