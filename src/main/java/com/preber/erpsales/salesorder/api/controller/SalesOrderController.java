package com.preber.erpsales.salesorder.api.controller;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpsales.global.security.BranchRoles;
import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.global.time.BusinessTime;
import com.preber.erpsales.salesorder.api.dto.request.CreateSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderSummary;
import com.preber.erpsales.salesorder.application.SalesOrderCreateService;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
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
    private final Clock clock;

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
}
