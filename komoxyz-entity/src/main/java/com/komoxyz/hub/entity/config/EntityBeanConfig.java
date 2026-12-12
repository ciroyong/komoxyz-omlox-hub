package com.komoxyz.hub.entity.config;

import com.komoxyz.hub.common.crs.CrsService;
import com.komoxyz.hub.common.crs.DefaultCrsService;
import com.komoxyz.hub.common.model.entity.Anchor;
import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.entity.domain.CanonicalDocumentMapper;
import com.komoxyz.hub.entity.domain.EntityTypes;
import com.komoxyz.hub.entity.repository.EntityRepository;
import com.komoxyz.hub.entity.service.EntityService;
import com.komoxyz.hub.entity.service.LocatingRuleSetService;
import com.komoxyz.hub.entity.service.support.CreationParametersResolver;
import com.komoxyz.hub.entity.service.support.EntityChangePublisher;
import com.komoxyz.hub.entity.service.support.OwnershipGuard;
import com.komoxyz.hub.entity.service.support.ZoneLookup;

import jakarta.validation.Validator;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * 五类实体的仓储与服务 Bean。
 *
 * <p>为什么用泛型 Bean 而不是 5 个 {@code @Service} 子类：CRUD / PATCH / 广播流程完全一致，
 * 差异已经收敛到 {@link EntityTypes} 的描述里。多写 5 个空壳类只会制造"某个实体少写一行"
 * 的机会，而这类偏差在测试里很难被逐个覆盖。
 *
 * <p>泛型按类型注入依赖 Spring 对 factory method 返回类型的 {@code ResolvableType} 解析，
 * {@code EntityRepository<Zone>} 与 {@code EntityRepository<Fence>} 不会混淆。
 */
@Configuration
public class EntityBeanConfig {

    @Bean
    public EntityRepository<Zone> zoneRepository(MongoTemplate mongo, CanonicalDocumentMapper mapper) {
        return new EntityRepository<>(EntityTypes.ZONE, mongo, mapper);
    }

    @Bean
    public EntityRepository<Trackable> trackableRepository(MongoTemplate mongo, CanonicalDocumentMapper mapper) {
        return new EntityRepository<>(EntityTypes.TRACKABLE, mongo, mapper);
    }

    @Bean
    public EntityRepository<LocationProvider> providerRepository(MongoTemplate mongo, CanonicalDocumentMapper mapper) {
        return new EntityRepository<>(EntityTypes.PROVIDER, mongo, mapper);
    }

    @Bean
    public EntityRepository<Fence> fenceRepository(MongoTemplate mongo, CanonicalDocumentMapper mapper) {
        return new EntityRepository<>(EntityTypes.FENCE, mongo, mapper);
    }

    @Bean
    public EntityRepository<Anchor> anchorRepository(MongoTemplate mongo, CanonicalDocumentMapper mapper) {
        return new EntityRepository<>(EntityTypes.ANCHOR, mongo, mapper);
    }

    @Bean
    public EntityService<Zone> zoneService(EntityRepository<Zone> repository, CanonicalDocumentMapper mapper,
                                           Validator validator, EntityChangePublisher publisher,
                                           OwnershipGuard ownership) {
        return new EntityService<>(EntityTypes.ZONE, repository, mapper, validator, publisher, ownership);
    }

    @Bean
    public EntityService<Trackable> trackableService(EntityRepository<Trackable> repository, CanonicalDocumentMapper mapper,
                                                     Validator validator, EntityChangePublisher publisher,
                                                     OwnershipGuard ownership) {
        return new EntityService<>(EntityTypes.TRACKABLE, repository, mapper, validator, publisher, ownership);
    }

    @Bean
    public EntityService<LocationProvider> providerService(EntityRepository<LocationProvider> repository,
                                                           CanonicalDocumentMapper mapper, Validator validator,
                                                           EntityChangePublisher publisher, OwnershipGuard ownership) {
        return new EntityService<>(EntityTypes.PROVIDER, repository, mapper, validator, publisher, ownership);
    }

    @Bean
    public EntityService<Fence> fenceService(EntityRepository<Fence> repository, CanonicalDocumentMapper mapper,
                                             Validator validator, EntityChangePublisher publisher,
                                             OwnershipGuard ownership) {
        return new EntityService<>(EntityTypes.FENCE, repository, mapper, validator, publisher, ownership);
    }

    @Bean
    public EntityService<Anchor> anchorService(EntityRepository<Anchor> repository, CanonicalDocumentMapper mapper,
                                               Validator validator, EntityChangePublisher publisher,
                                               OwnershipGuard ownership) {
        return new EntityService<>(EntityTypes.ANCHOR, repository, mapper, validator, publisher, ownership);
    }

    /** 坐标变换是 common 的纯计算组件，不是 Spring Bean；在此注册以免每个 Controller 各自 new。 */
    @Bean
    public CrsService crsService() {
        return new DefaultCrsService();
    }

    /** fromlocal 只读 zone 当标定依据，不经过 CRUD 权限流程。 */
    @Bean
    public ZoneLookup zoneLookup(EntityService<Zone> zoneService) {
        return zoneId -> zoneService.get(zoneId.toString());
    }

    @Bean
    public CreationParametersResolver creationParametersResolver(CrsService crsService, ZoneLookup zoneLookup) {
        return new CreationParametersResolver(crsService, zoneLookup);
    }

    /** 规则集服务只依赖一个广播函数，不直接依赖 RocketMQTemplate，便于单测替换。 */
    @Bean
    public LocatingRuleSetService.EntityChangedBus entityChangedBus(EntityChangePublisher publisher) {
        return publisher::publish;
    }
}
