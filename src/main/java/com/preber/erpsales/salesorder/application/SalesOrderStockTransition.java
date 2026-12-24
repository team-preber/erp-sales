package com.preber.erpsales.salesorder.application;

import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.salesorder.api.dto.request.ApproveSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.ReceiveSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderSummary;

/**
 * 재고 반영이 필요한 상태 전이 (SO-05 승인, SO-08 도착 확인)
 * erp.sales.stock-saga.enabled 값에 따라 구현 하나만 빈으로 등록된다.
 * - false: SalesOrderStockTransitionService. Inventory API를 부르고 결과까지 받은 뒤 응답한다.
 * - true: SalesOrderStockSagaService. Inventory에 메시지로 요청하고 처리 중 상태로 바로 응답한다.
 */
public interface SalesOrderStockTransition {

    SalesOrderSummary approve(Long salesOrderId, ApproveSalesOrderRequest request, SalesUser user);

    SalesOrderSummary receive(Long salesOrderId, ReceiveSalesOrderRequest request, SalesUser user);
}
