package com.preber.erpsales.salesorder.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.salesorder.api.dto.request.CreateSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.CreateSalesOrderRequest.Line;
import com.preber.erpsales.salesorder.domain.Actor;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.Urgency;
import com.preber.erpsales.salesorder.exception.ItemUnavailableException;
import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import com.preber.erpsales.salesorder.infra.inventory.InventoryWarehouse;
import com.preber.erpsales.salesorder.infra.inventory.InventoryWarehouseReader;
import com.preber.erpsales.salesorder.infra.item.ItemInfo;
import com.preber.erpsales.salesorder.infra.item.ItemReader;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SalesOrderCreateServiceTest {

    // 서울 2026-12-14 10:00
    private static final Instant NOW = Instant.parse("2026-12-14T01:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
    private static final SalesUser BRANCH_USER = new SalesUser(20L, "이지점", "BRANCH_STAFF", 102L);

    private static final InventoryWarehouse BRANCH =
            new InventoryWarehouse(102L, "강남 지점", "BRANCH", 1L, "서울 창고", true);
    private static final InventoryWarehouse SUPPLY =
            new InventoryWarehouse(1L, "서울 창고", "HQ", null, null, true);
    private static final ItemInfo OIL_FILTER = new ItemInfo(214L, "EN-FLT-001", "오일필터", "EA", 12000L, true);
    private static final ItemInfo BRAKE_PAD = new ItemInfo(215L, "BR-PAD-002", "브레이크 패드", "SET", 45000L, true);

    @Mock
    private InventoryWarehouseReader warehouseReader;

    @Mock
    private ItemReader itemReader;

    @Mock
    private SalesOrderCreator salesOrderCreator;

    private SalesOrderCreateService service;

    @BeforeEach
    void setUp() {
        service = new SalesOrderCreateService(
                warehouseReader, itemReader, salesOrderCreator, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static CreateSalesOrderRequest request(LocalDate desiredArrivalDate, List<Line> lines) {
        return new CreateSalesOrderRequest(desiredArrivalDate, "주말 전 도착 부탁드립니다", lines);
    }

    private static CreateSalesOrderRequest request(List<Line> lines) {
        return request(TODAY.plusDays(3), lines);
    }

    private static CreateSalesOrderRequest validRequest() {
        return request(List.of(new Line(214L, 3L, null), new Line(215L, 1L, Urgency.URGENT)));
    }

    private void givenWarehouses(InventoryWarehouse branch, InventoryWarehouse supply) {
        given(warehouseReader.read(102L)).willReturn(Optional.ofNullable(branch));
        if (branch != null && branch.supplyWarehouseId() != null && branch.active() && "BRANCH".equals(branch.type())) {
            given(warehouseReader.read(branch.supplyWarehouseId())).willReturn(Optional.ofNullable(supply));
        }
    }

    private static void assertErrorCode(Throwable thrown, SalesErrorCode errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(SalesException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    private void assertNoExternalCallAndNoSave() {
        then(warehouseReader).should(never()).read(anyLong());
        then(itemReader).should(never()).readAll(any());
        then(salesOrderCreator).should(never()).create(any(), any());
    }

    @Nested
    @DisplayName("정상 등록")
    class Create {

        @Test
        @DisplayName("출고 창고는 지점 창고의 담당 공급 창고이고, 창고와 부품, 요청자 스냅샷을 저장 구간에 넘긴다")
        void passesSnapshotsToCreator() {
            givenWarehouses(BRANCH, SUPPLY);
            given(itemReader.readAll(List.of(214L, 215L))).willReturn(List.of(OIL_FILTER, BRAKE_PAD));
            CreateSalesOrderRequest request = validRequest();
            SalesOrder saved = request.toEntity("SO-2026-0001", new SalesOrderCreateContext(
                    BRANCH, SUPPLY, Map.of(214L, OIL_FILTER, 215L, BRAKE_PAD), BRANCH_USER.toActor(), NOW));
            ArgumentCaptor<SalesOrderCreateContext> context = ArgumentCaptor.forClass(SalesOrderCreateContext.class);
            given(salesOrderCreator.create(any(), context.capture())).willReturn(saved);

            SalesOrder result = service.create(request, BRANCH_USER);

            assertThat(result).isSameAs(saved);
            SalesOrderCreateContext captured = context.getValue();
            assertThat(captured.branchWarehouse()).isEqualTo(BRANCH);
            assertThat(captured.shippingWarehouse()).isEqualTo(SUPPLY);
            assertThat(captured.items()).containsOnlyKeys(214L, 215L);
            assertThat(captured.requester()).isEqualTo(new Actor(20L, "이지점", "BRANCH_STAFF"));
            assertThat(captured.requestedAt()).isEqualTo(NOW);
        }
    }

    @Nested
    @DisplayName("도착 희망일")
    class ArrivalDate {

        private void givenValidExternals() {
            givenWarehouses(BRANCH, SUPPLY);
            given(itemReader.readAll(List.of(214L))).willReturn(List.of(OIL_FILTER));
        }

        private CreateSalesOrderRequest requestArrivingOn(LocalDate date) {
            return request(date, List.of(new Line(214L, 1L, null)));
        }

        @Test
        @DisplayName("오늘이면 INVALID_ARRIVAL_DATE이고 외부 조회와 저장을 하지 않는다")
        void rejectsToday() {
            Throwable thrown = catchThrowable(() -> service.create(requestArrivingOn(TODAY), BRANCH_USER));

            assertErrorCode(thrown, SalesErrorCode.INVALID_ARRIVAL_DATE);
            assertNoExternalCallAndNoSave();
        }

        @Test
        @DisplayName("내일이면 등록할 수 있다")
        void allowsTomorrow() {
            givenValidExternals();

            service.create(requestArrivingOn(TODAY.plusDays(1)), BRANCH_USER);

            then(salesOrderCreator).should().create(any(), any());
        }

        @Test
        @DisplayName("60일 뒤면 등록할 수 있다")
        void allowsSixtyDaysLater() {
            givenValidExternals();

            service.create(requestArrivingOn(TODAY.plusDays(60)), BRANCH_USER);

            then(salesOrderCreator).should().create(any(), any());
        }

        @Test
        @DisplayName("61일 뒤면 INVALID_ARRIVAL_DATE")
        void rejectsSixtyOneDaysLater() {
            Throwable thrown = catchThrowable(() -> service.create(requestArrivingOn(TODAY.plusDays(61)), BRANCH_USER));

            assertErrorCode(thrown, SalesErrorCode.INVALID_ARRIVAL_DATE);
            assertNoExternalCallAndNoSave();
        }

        @Test
        @DisplayName("오늘은 서울 날짜 기준이라 UTC 12-14 15:00(서울 12-15 0시)에는 12-15가 오늘이 된다")
        void usesSeoulDate() {
            SalesOrderCreateService midnightService = new SalesOrderCreateService(warehouseReader, itemReader,
                    salesOrderCreator, Clock.fixed(Instant.parse("2026-12-14T15:00:00Z"), ZoneOffset.UTC));

            Throwable thrown = catchThrowable(
                    () -> midnightService.create(requestArrivingOn(LocalDate.of(2026, 12, 15)), BRANCH_USER));

            assertErrorCode(thrown, SalesErrorCode.INVALID_ARRIVAL_DATE);
        }

        @Test
        @DisplayName("UTC 12-14 14:59(서울 12-14 23:59)에는 12-15가 내일이라 등록할 수 있다")
        void allowsTomorrowJustBeforeSeoulMidnight() {
            givenValidExternals();
            SalesOrderCreateService beforeMidnightService = new SalesOrderCreateService(warehouseReader, itemReader,
                    salesOrderCreator, Clock.fixed(Instant.parse("2026-12-14T14:59:59Z"), ZoneOffset.UTC));

            beforeMidnightService.create(requestArrivingOn(LocalDate.of(2026, 12, 15)), BRANCH_USER);

            then(salesOrderCreator).should().create(any(), any());
        }
    }

    @Nested
    @DisplayName("요청 품목")
    class Lines {

        @Test
        @DisplayName("같은 부품이 두 번 있으면 DUPLICATE_ITEM이고 외부 조회와 저장을 하지 않는다")
        void rejectsDuplicateItem() {
            CreateSalesOrderRequest request = request(List.of(new Line(214L, 1L, null), new Line(214L, 2L, null)));

            assertErrorCode(catchThrowable(() -> service.create(request, BRANCH_USER)), SalesErrorCode.DUPLICATE_ITEM);
            assertNoExternalCallAndNoSave();
        }

        @Test
        @DisplayName("51행이면 TOO_MANY_LINES이고 외부 조회와 저장을 하지 않는다")
        void rejectsTooManyLines() {
            List<Line> lines = new ArrayList<>();
            for (long itemId = 1; itemId <= 51; itemId++) {
                lines.add(new Line(itemId, 1L, null));
            }

            assertErrorCode(catchThrowable(() -> service.create(request(lines), BRANCH_USER)),
                    SalesErrorCode.TOO_MANY_LINES);
            assertNoExternalCallAndNoSave();
        }

        @Test
        @DisplayName("50행이면 등록할 수 있다")
        void allowsFiftyLines() {
            List<Line> lines = new ArrayList<>();
            List<ItemInfo> items = new ArrayList<>();
            for (long itemId = 1; itemId <= 50; itemId++) {
                lines.add(new Line(itemId, 1L, null));
                items.add(new ItemInfo(itemId, "SKU-" + itemId, "부품" + itemId, "EA", 1000L, true));
            }
            givenWarehouses(BRANCH, SUPPLY);
            given(itemReader.readAll(any())).willReturn(items);

            service.create(request(lines), BRANCH_USER);

            then(salesOrderCreator).should().create(any(), any());
        }
    }

    @Nested
    @DisplayName("출고 창고 매핑")
    class ShipWarehouse {

        private void assertNotMappedAndNoItemCall() {
            assertErrorCode(catchThrowable(() -> service.create(validRequest(), BRANCH_USER)),
                    SalesErrorCode.SHIP_WAREHOUSE_NOT_MAPPED);
            then(itemReader).should(never()).readAll(any());
            then(salesOrderCreator).should(never()).create(any(), any());
        }

        @Test
        @DisplayName("지점 창고가 없으면 SHIP_WAREHOUSE_NOT_MAPPED")
        void rejectsMissingBranch() {
            givenWarehouses(null, null);

            assertNotMappedAndNoItemCall();
        }

        @Test
        @DisplayName("지점 창고가 비활성이면 SHIP_WAREHOUSE_NOT_MAPPED")
        void rejectsInactiveBranch() {
            givenWarehouses(new InventoryWarehouse(102L, "강남 지점", "BRANCH", 1L, "서울 창고", false), SUPPLY);

            assertNotMappedAndNoItemCall();
        }

        @Test
        @DisplayName("소속 창고가 BRANCH가 아니면 SHIP_WAREHOUSE_NOT_MAPPED")
        void rejectsNonBranch() {
            givenWarehouses(new InventoryWarehouse(102L, "서울 창고", "HQ", null, null, true), SUPPLY);

            assertNotMappedAndNoItemCall();
        }

        @Test
        @DisplayName("소속 창고 클레임이 없으면 Inventory를 부르지 않고 SHIP_WAREHOUSE_NOT_MAPPED")
        void rejectsUserWithoutWarehouse() {
            SalesUser hqUser = new SalesUser(10L, "김본사", "HQ_MANAGER", null);

            assertErrorCode(catchThrowable(() -> service.create(validRequest(), hqUser)),
                    SalesErrorCode.SHIP_WAREHOUSE_NOT_MAPPED);
            assertNoExternalCallAndNoSave();
        }

        @Test
        @DisplayName("담당 공급 창고가 지정되어 있지 않으면 SHIP_WAREHOUSE_NOT_MAPPED")
        void rejectsBranchWithoutSupply() {
            givenWarehouses(new InventoryWarehouse(102L, "강남 지점", "BRANCH", null, null, true), null);

            assertNotMappedAndNoItemCall();
        }

        @Test
        @DisplayName("담당 공급 창고가 없으면 SHIP_WAREHOUSE_NOT_MAPPED")
        void rejectsMissingSupply() {
            givenWarehouses(BRANCH, null);

            assertNotMappedAndNoItemCall();
        }

        @Test
        @DisplayName("담당 공급 창고가 비활성이면 SHIP_WAREHOUSE_NOT_MAPPED")
        void rejectsInactiveSupply() {
            givenWarehouses(BRANCH, new InventoryWarehouse(1L, "서울 창고", "HQ", null, null, false));

            assertNotMappedAndNoItemCall();
        }
    }

    @Nested
    @DisplayName("부품")
    class Items {

        @Test
        @DisplayName("미등록과 비활성 부품을 라인 위치와 함께 errors에 모아 ITEM_UNAVAILABLE")
        void collectsUnavailableItems() {
            givenWarehouses(BRANCH, SUPPLY);
            ItemInfo inactive = new ItemInfo(215L, "BR-PAD-002", "브레이크 패드", "SET", 45000L, false);
            given(itemReader.readAll(List.of(214L, 215L, 999L))).willReturn(List.of(OIL_FILTER, inactive));
            CreateSalesOrderRequest request = request(List.of(
                    new Line(214L, 1L, null), new Line(215L, 1L, null), new Line(999L, 1L, null)));

            Throwable thrown = catchThrowable(() -> service.create(request, BRANCH_USER));

            assertThat(thrown).isInstanceOfSatisfying(ItemUnavailableException.class, exception -> {
                assertThat(exception.getErrorCode()).isEqualTo(SalesErrorCode.ITEM_UNAVAILABLE);
                assertThat(exception.getErrors())
                        .extracting(FieldErrorResponse::field, FieldErrorResponse::reason)
                        .containsExactly(
                                tuple("lines[1].itemId", "사용 중지된 부품입니다. (BR-PAD-002 브레이크 패드)"),
                                tuple("lines[2].itemId", "등록되지 않은 부품입니다. (부품 ID 999)"));
            });
            then(salesOrderCreator).should(never()).create(any(), any());
        }
    }

    @Nested
    @DisplayName("외부 서비스 장애")
    class Unavailable {

        @Test
        @DisplayName("Inventory 장애는 INVENTORY_SERVICE_UNAVAILABLE을 그대로 전파한다")
        void propagatesInventoryUnavailable() {
            given(warehouseReader.read(102L))
                    .willThrow(new SalesException(SalesErrorCode.INVENTORY_SERVICE_UNAVAILABLE));

            assertErrorCode(catchThrowable(() -> service.create(validRequest(), BRANCH_USER)),
                    SalesErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
            then(salesOrderCreator).should(never()).create(any(), any());
        }

        @Test
        @DisplayName("Item 장애는 ITEM_SERVICE_UNAVAILABLE을 그대로 전파한다")
        void propagatesItemUnavailable() {
            givenWarehouses(BRANCH, SUPPLY);
            given(itemReader.readAll(any())).willThrow(new SalesException(SalesErrorCode.ITEM_SERVICE_UNAVAILABLE));

            assertErrorCode(catchThrowable(() -> service.create(validRequest(), BRANCH_USER)),
                    SalesErrorCode.ITEM_SERVICE_UNAVAILABLE);
            then(salesOrderCreator).should(never()).create(any(), any());
        }
    }
}
