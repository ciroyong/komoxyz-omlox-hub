package com.komoxyz.hub.ops.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.model.entity.Zone;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code zone} 文档回读成规范 {@link Zone}。
 *
 * <p>这里钉住的是"id 从哪来"：entity 写入时 {@code id} 与 {@code _id} 同时存在，
 * 但手工导入/历史数据的文档往往只有 {@code _id}。若运维面直接丢掉 {@code _id}，
 * {@code /health/zones/summary} 会输出没有 id 的 zone，前端无法点进去查单个 zone。
 */
class ZoneRepositoryTest {

    private static final String ZONE_ID = "11111111-1111-1111-1111-111111111111";

    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final ZoneRepository repository = new ZoneRepository(mongo, new ObjectMapper());

    @Test
    void fallsBackToMongoIdWhenDocumentHasNoIdField() {
        when(mongo.findAll(Document.class, "zone")).thenReturn(List.of(document()));

        Zone zone = repository.findAll().get(0);

        assertThat(zone.id()).hasToString(ZONE_ID);
        assertThat(zone.type().wire()).isEqualTo("uwb");
        assertThat(zone.foreignId()).isEqualTo("smoke-floor");
    }

    @Test
    void prefersTheIdFieldWhenBothArePresent() {
        Document document = document();
        document.put("id", "22222222-2222-2222-2222-222222222222");
        when(mongo.findAll(Document.class, "zone")).thenReturn(List.of(document));

        assertThat(repository.findAll().get(0).id()).hasToString("22222222-2222-2222-2222-222222222222");
    }

    @Test
    void ignoresNonUuidMongoIdInsteadOfFailingTheWholeList() {
        Document document = document();
        document.put("_id", "65f0c0ffee00000000000000");
        when(mongo.findAll(Document.class, "zone")).thenReturn(List.of(document));

        assertThat(repository.findAll().get(0).id()).isNull();
    }

    @Test
    void findByIdReadsThroughTheMongoId() {
        when(mongo.findOne(any(), eq(Document.class), eq("zone"))).thenReturn(document());

        assertThat(repository.findById(ZONE_ID)).isPresent();
    }

    private static Document document() {
        return new Document("_id", ZONE_ID)
                .append("version", 0)
                .append("type", "uwb")
                .append("foreign_id", "smoke-floor");
    }
}
