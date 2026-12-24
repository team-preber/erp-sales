package com.preber.erpsales.salesorder.api.controller;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpsales.global.security.AllRoles;
import com.preber.erpsales.global.security.BranchRoles;
import com.preber.erpsales.global.security.HqManagerRoles;
import com.preber.erpsales.global.security.HqRoles;
import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.global.time.BusinessTime;
import com.preber.erpsales.salesorder.api.dto.request.ApproveSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.PendingSalesOrderSearchRequest;
import com.preber.erpsales.salesorder.api.dto.request.CancelSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.CreateSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.ReceiveSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.RejectSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.SalesOrderSearchRequest;
import com.preber.erpsales.salesorder.api.dto.response.PendingSalesOrder;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderDetail;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderOverview;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderSummary;
import com.preber.erpsales.salesorder.application.SalesOrderCommandService;
import com.preber.erpsales.salesorder.application.SalesOrderCreateService;
import com.preber.erpsales.salesorder.application.SalesOrderQueryService;
import com.preber.erpsales.salesorder.application.SalesOrderStockTransition;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 지점 발주 (SO)
 * 로그인 사용자는 Access Token 클레임에서 SalesUser로 꺼낸다.
 */
@Tag(name = "지점 발주", description = "지점 발주 요청, 승인, 반려, 취소, 도착 확인 API")
@ApiResponse(responseCode = "401", description = "UNAUTHORIZED: 토큰 없음, 만료, 위조")
@RestController
@RequestMapping("/api/v1/sales-orders")
@RequiredArgsConstructor
public class SalesOrderController {

    private final SalesOrderCreateService salesOrderCreateService;
    private final SalesOrderQueryService salesOrderQueryService;
    private final SalesOrderCommandService salesOrderCommandService;
    private final SalesOrderStockTransition salesOrderStockTransition;
    private final Clock clock;

    @Operation(
            summary = "발주 목록 (SO-01)",
            description = """
                    - 허용 권한: ALL
                    - 본사 역할은 전체 지점, 지점 역할은 본인 지점 발주만 (branchWarehouseId는 무시)
                    - 상태 기본값은 REJECTED, CANCELED를 뺀 전체
                    - 요청일 기간은 서울 날짜 기준, 기본 최근 90일, 최대 365일
                    - 정렬: requestedAt,desc(기본), desiredArrivalDate,asc, urgency,desc
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(
            responseCode = "400",
            description = """
                    - INVALID_INPUT_VALUE: 검색 조건 형식 오류
                    - INVALID_PERIOD: 시작일이 종료일보다 늦거나 365일 초과
                    - SORT_NOT_ALLOWED: 허용하지 않는 정렬
                    """
    )
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 역할 없음")
    @AllRoles
    @GetMapping
    public ErpResponse<PageResponse<SalesOrderSummary>> search(
            @ParameterObject @Valid @ModelAttribute SalesOrderSearchRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ErpResponse.ok(salesOrderQueryService.search(request, SalesUser.from(jwt)));
    }

    @Operation(
            summary = "발주 현황 KPI (SO-02)",
            description = """
                    - 허용 권한: ALL
                    - 목록의 기간, 상태 필터와 무관하게 지금 기준으로 집계
                    - 지점 범위는 목록과 같다 (지점 역할은 본인 지점으로 고정, branchWarehouseId 무시)
                    - 지연: 요청 또는 승인 상태이고 도착 희망일이 오늘(서울)보다 이전
                    - 도착 완료, 반려와 취소는 오늘 포함 최근 30일
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(responseCode = "400", description = "INVALID_INPUT_VALUE: 창고 ID 형식 오류")
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 역할 없음")
    @AllRoles
    @GetMapping("/overview")
    public ErpResponse<SalesOrderOverview> getOverview(
            @Parameter(description = "요청 지점 창고 ID (본사 역할만 적용)", example = "102")
            @RequestParam(required = false) @Positive(message = "창고 ID는 양수여야 합니다.") Long branchWarehouseId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ErpResponse.ok(salesOrderQueryService.getOverview(branchWarehouseId, SalesUser.from(jwt)));
    }

    @Operation(
            summary = "처리 대기 발주 (DA-02)",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF
                    - 본사 대시보드 처리 대기 탭 전용. 전체 지점 발주를 대상으로 한다
                    - REQUESTED: 승인 대기 발주를 요청 일시가 이른 순서로
                    - OVERDUE: 승인 상태이고 도착 희망일이 오늘(서울)보다 이전인 발주를 희망일이 이른 순서로
                    - 목록(SO-01)과 달리 요청일 기간 제한이 없다. 페이지 기본 0, 크기 기본 10, 최대 50
                    - 대시보드 미리보기는 size로 건수를 정한다. 탭 건수는 SO-02 또는 응답의 totalElements를 쓴다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(
            responseCode = "400",
            description = "INVALID_INPUT_VALUE: 알 수 없는 type, 페이지 번호 0 미만, 페이지 크기 1~50 밖"
    )
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 본사 역할이 아님")
    @HqRoles
    @GetMapping("/pending")
    public ErpResponse<PageResponse<PendingSalesOrder>> getPendingOrders(
            @ParameterObject @Valid @ModelAttribute PendingSalesOrderSearchRequest request
    ) {
        return ErpResponse.ok(salesOrderQueryService.getPendingOrders(request));
    }

    @Operation(
            summary = "발주 상세 (SO-03)",
            description = """
                    - 허용 권한: ALL
                    - 지점 역할은 본인 지점 발주만. 다른 지점 발주는 없는 발주와 같은 404
                    - 품목 라인(라인 번호 순)과 처리 이력(기록 순)을 함께 내려준다
                    - 금액(단가, 라인 금액)은 역할과 관계없이 내려준다
                    - 출고 창고 가용 재고는 포함하지 않는다 (Inventory에서 따로 조회)
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(responseCode = "400", description = "INVALID_INPUT_VALUE: 발주 ID 형식 오류")
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 역할 없음")
    @ApiResponse(responseCode = "404", description = "SALES_ORDER_NOT_FOUND: 없는 발주 또는 다른 지점 발주")
    @AllRoles
    @GetMapping("/{salesOrderId}")
    public ErpResponse<SalesOrderDetail> getDetail(
            @PathVariable Long salesOrderId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ErpResponse.ok(salesOrderQueryService.getDetail(salesOrderId, SalesUser.from(jwt)));
    }

    @Operation(
            summary = "발주 요청 등록 (SO-04)",
            description = """
                    - 허용 권한: BRANCH_MANAGER, BRANCH_STAFF
                    - 요청 지점 창고는 토큰의 소속 창고, 출고 창고는 그 지점 창고의 담당 공급 창고
                    - 도착 희망일은 한국 날짜 기준 내일부터 60일 이내, 품목은 1~50행, 같은 부품 중복 불가
                    - 창고명과 부품 정보(SKU, 품명, 단위, 단가)는 요청 시점 값으로 저장한다
                    """
    )
    @ApiResponse(responseCode = "201", description = "등록 성공")
    @ApiResponse(
            responseCode = "400",
            description = """
                    - INVALID_INPUT_VALUE: 필수 값 누락, 형식 오류, 메모 500자 초과, 수량 1 미만
                    - INVALID_ARRIVAL_DATE: 도착 희망일이 내일부터 60일 이내가 아님
                    - TOO_MANY_LINES: 품목 50행 초과
                    - DUPLICATE_ITEM: 같은 부품 중복
                    - ITEM_UNAVAILABLE: 미등록 또는 비활성 부품 (errors에 문제 라인 표시)
                    """
    )
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 지점 역할 아님")
    @ApiResponse(
            responseCode = "409",
            description = "SHIP_WAREHOUSE_NOT_MAPPED: 지점 창고 없음 또는 비활성, 담당 공급 창고 없음 또는 비활성"
    )
    @ApiResponse(
            responseCode = "503",
            description = "INVENTORY_SERVICE_UNAVAILABLE, ITEM_SERVICE_UNAVAILABLE: 창고 또는 부품 조회 실패"
    )
    @BranchRoles
    @PostMapping
    public ErpResponse<SalesOrderSummary> create(
            @Valid @RequestBody CreateSalesOrderRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        SalesUser user = SalesUser.from(jwt);
        SalesOrder order = salesOrderCreateService.create(request, user);
        return ErpResponse.created(SalesOrderSummary.from(order, user, BusinessTime.today(clock)));
    }

    @Operation(
            summary = "발주 반려 (SO-06)",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER
                    - REQUESTED 상태에서만, 재고 변동 없음
                    - 사유 코드: OUT_OF_STOCK, POLICY_VIOLATION, DUPLICATE_REQUEST, OTHER (OTHER면 메모 필수)
                    - version은 조회한 발주의 version
                    """
    )
    @ApiResponse(responseCode = "200", description = "반려 성공 (발주 요약)")
    @ApiResponse(responseCode = "400", description = "INVALID_INPUT_VALUE: 형식 오류, MEMO_REQUIRED: 사유 OTHER인데 메모 없음")
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: ADMIN, HQ_MANAGER 아님")
    @ApiResponse(responseCode = "404", description = "SALES_ORDER_NOT_FOUND: 없는 발주")
    @ApiResponse(
            responseCode = "409",
            description = "INVALID_STATUS: 요청 상태가 아님, VERSION_CONFLICT: 다른 사용자가 먼저 변경"
    )
    @HqManagerRoles
    @PostMapping("/{salesOrderId}/reject")
    public ErpResponse<SalesOrderSummary> reject(
            @PathVariable Long salesOrderId,
            @Valid @RequestBody RejectSalesOrderRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ErpResponse.ok(salesOrderCommandService.reject(salesOrderId, request, SalesUser.from(jwt)));
    }

    @Operation(
            summary = "발주 요청 취소 (SO-07)",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER는 전체, BRANCH_MANAGER는 본인 지점, BRANCH_STAFF는 본인 지점에서 본인이 요청한 발주
                    - REQUESTED 상태에서만, 재고 변동 없음
                    - 사유 코드: BRANCH_WITHDRAWN, INPUT_ERROR, DUPLICATE_REQUEST, STOCK_UNAVAILABLE, OTHER (OTHER면 메모 필수)
                    - 다른 지점 발주는 없는 발주와 같은 404
                    """
    )
    @ApiResponse(responseCode = "200", description = "취소 성공 (발주 요약)")
    @ApiResponse(responseCode = "400", description = "INVALID_INPUT_VALUE: 형식 오류, MEMO_REQUIRED: 사유 OTHER인데 메모 없음")
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: HQ_STAFF, 다른 직원이 요청한 발주(BRANCH_STAFF)")
    @ApiResponse(responseCode = "404", description = "SALES_ORDER_NOT_FOUND: 없는 발주 또는 다른 지점 발주")
    @ApiResponse(
            responseCode = "409",
            description = "INVALID_STATUS: 요청 상태가 아님, VERSION_CONFLICT: 다른 사용자가 먼저 변경"
    )
    @AllRoles
    @PostMapping("/{salesOrderId}/cancel")
    public ErpResponse<SalesOrderSummary> cancel(
            @PathVariable Long salesOrderId,
            @Valid @RequestBody CancelSalesOrderRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ErpResponse.ok(salesOrderCommandService.cancel(salesOrderId, request, SalesUser.from(jwt)));
    }

    @Operation(
            summary = "발주 승인 (SO-05)",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER
                    - REQUESTED 상태에서만. 출고 창고 재고를 발주 수량만큼 차감(Inventory)한 뒤 APPROVED로 바꾼다
                    - version은 조회한 발주의 version
                    - 메시지 방식(erp.sales.stock-saga.enabled=true)이면 202와 APPROVING으로 바로 응답한다. 결과가 오면 APPROVED,
                      재고 부족 등으로 거절되면 REQUESTED로 바뀐다 (이때 INSUFFICIENT_STOCK, 503은 응답하지 않음)
                    - 재고는 반영됐는데 상태 변경이 실패했으면 같은 요청을 다시 보내면 된다(Inventory는 발주 ID로 한 번만 반영)
                    """
    )
    @ApiResponse(responseCode = "200", description = "승인 성공 (발주 요약)")
    @ApiResponse(responseCode = "202", description = "메시지 방식: 승인 접수 (APPROVING 상태의 발주 요약)")
    @ApiResponse(responseCode = "400", description = "INVALID_INPUT_VALUE: version 누락")
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: ADMIN, HQ_MANAGER 아님")
    @ApiResponse(responseCode = "404", description = "SALES_ORDER_NOT_FOUND: 없는 발주")
    @ApiResponse(
            responseCode = "409",
            description = """
                    - INVALID_STATUS: 요청 상태가 아님
                    - VERSION_CONFLICT: 다른 사용자가 먼저 변경
                    - INSUFFICIENT_STOCK: 출고 창고 재고 부족 (errors에 부족한 라인)
                    """
    )
    @ApiResponse(responseCode = "503", description = "INVENTORY_SERVICE_UNAVAILABLE: 재고 반영 실패")
    @HqManagerRoles
    @PostMapping("/{salesOrderId}/approve")
    public ErpResponse<SalesOrderSummary> approve(
            @PathVariable Long salesOrderId,
            @Valid @RequestBody ApproveSalesOrderRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return stockResponse(salesOrderStockTransition.approve(salesOrderId, request, SalesUser.from(jwt)));
    }

    @Operation(
            summary = "발주 도착 확인 (SO-08)",
            description = """
                    - 허용 권한: BRANCH_MANAGER, BRANCH_STAFF (본인 지점 발주)
                    - APPROVED 상태에서만. 지점 창고 재고를 발주 수량만큼 늘린(Inventory) 뒤 RECEIVED로 바꾼다
                    - 메시지 방식(erp.sales.stock-saga.enabled=true)이면 202와 RECEIVING으로 바로 응답한다. 결과가 오면 RECEIVED,
                      거절되면 APPROVED로 바뀐다 (이때 503은 응답하지 않음)
                    - 도착일은 한국 날짜 기준 승인일부터 오늘까지
                    - 다른 지점 발주는 없는 발주와 같은 404
                    """
    )
    @ApiResponse(responseCode = "200", description = "도착 확인 성공 (발주 요약)")
    @ApiResponse(responseCode = "202", description = "메시지 방식: 도착 확인 접수 (RECEIVING 상태의 발주 요약)")
    @ApiResponse(
            responseCode = "400",
            description = "INVALID_INPUT_VALUE: 형식 오류, INVALID_ARRIVAL_DATE: 도착일이 승인일 전이거나 미래"
    )
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 지점 역할 아님")
    @ApiResponse(responseCode = "404", description = "SALES_ORDER_NOT_FOUND: 없는 발주 또는 다른 지점 발주")
    @ApiResponse(
            responseCode = "409",
            description = "INVALID_STATUS: 승인 상태가 아님, VERSION_CONFLICT: 다른 사용자가 먼저 변경"
    )
    @ApiResponse(responseCode = "503", description = "INVENTORY_SERVICE_UNAVAILABLE: 재고 반영 실패")
    @BranchRoles
    @PostMapping("/{salesOrderId}/receive")
    public ErpResponse<SalesOrderSummary> receive(
            @PathVariable Long salesOrderId,
            @Valid @RequestBody ReceiveSalesOrderRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return stockResponse(salesOrderStockTransition.receive(salesOrderId, request, SalesUser.from(jwt)));
    }

    // 메시지 방식은 재고 반영 결과를 기다리지 않으므로 202, API 호출 방식은 전이까지 끝났으므로 200
    private static ErpResponse<SalesOrderSummary> stockResponse(SalesOrderSummary summary) {
        return summary.status().isProcessing() ? ErpResponse.accepted(summary) : ErpResponse.ok(summary);
    }
}
