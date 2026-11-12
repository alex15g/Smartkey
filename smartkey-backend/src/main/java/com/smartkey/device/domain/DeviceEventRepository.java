package com.smartkey.device.domain;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeviceEventRepository extends JpaRepository<DeviceEvent, UUID> {

    List<DeviceEvent> findByKeyBoxIdOrderByOccurredAtDesc(UUID keyBoxId, Pageable pageable);
}
