package org.simplepoint.plugin.notification.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.data.jpa.base.BaseRepository;
import org.simplepoint.plugin.notification.api.entity.MobilePushDevice;
import org.simplepoint.plugin.notification.api.repository.MobilePushDeviceRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** JPA persistence for registered mobile push devices. */
@Repository
public interface JpaMobilePushDeviceRepository
    extends BaseRepository<MobilePushDevice, String>, MobilePushDeviceRepository {

  @Override
  @Query("""
      select d from MobilePushDevice d
      where d.userId = :userId
        and d.deviceId = :deviceId
        and d.deletedAt is null
      """)
  Optional<MobilePushDevice> findByUserIdAndDeviceId(
      @Param("userId") String userId,
      @Param("deviceId") String deviceId
  );

  @Override
  @Query("""
      select d from MobilePushDevice d
      where d.userId = :userId
        and d.active = true
        and d.deletedAt is null
      order by d.lastSeenAt desc
      """)
  List<MobilePushDevice> findActiveByUserId(@Param("userId") String userId);

  @Override
  @Query("""
      select d from MobilePushDevice d
      where d.pushToken = :pushToken
        and d.deletedAt is null
      """)
  List<MobilePushDevice> findByPushToken(@Param("pushToken") String pushToken);

  @Override
  @Query("""
      select d from MobilePushDevice d
      where d.deletedAt is null
        and (:userId is null or d.userId = :userId)
        and (:active is null or d.active = :active)
      order by d.lastSeenAt desc, d.id desc
      """)
  Page<MobilePushDevice> findPage(
      @Param("userId") String userId,
      @Param("active") Boolean active,
      Pageable pageable);
}
