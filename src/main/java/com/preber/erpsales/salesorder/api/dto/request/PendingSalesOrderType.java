package com.preber.erpsales.salesorder.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 처리 대기 발주 탭 (DA-02)
 */
@Schema(description = "처리 대기 탭 (REQUESTED: 승인 대기, OVERDUE: 도착 희망일이 지난 승인 발주)")
public enum PendingSalesOrderType {
    REQUESTED,
    OVERDUE
}
