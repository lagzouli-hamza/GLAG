package com.glag.gmaildashboard.repository;

import com.glag.gmaildashboard.entity.AppSetting;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppSettingRepository extends JpaRepository<AppSetting, String> {
}
