package com.preber.erpsales.salesorder.application;

import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.global.time.BusinessTime;
import com.preber.erpsales.salesorder.api.dto.request.ApproveSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.ReceiveSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderSummary;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.SalesOrderActionPolicy;
import com.preber.erpsales.salesorder.domain.SalesOrderLine;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import com.preber.erpsales.salesorder.infra.inventory.SalesOrderStockRequest;
import com.preber.erpsales.salesorder.infra.inventory.SalesOrderStockWriter;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 재고 반영이 필요한 상태 전이 (SO-05 승인은 출고 창고 출고, SO-08 도착 확인은 지점 창고 입고)
 *
 * Inventory 호출 중에 DB 커넥션과 행을 잡지 않도록 세 단계로 나눈다.
 * 1. 읽기 트랜잭션: 404, 403, 요청 version(409 VERSION_CONFLICT), 상태(409 INVALID_STATUS), 도착일(400)을 확인하고
 *    Inventory에 보낼 값과 version을 스냅샷으로 남긴다. 여기서 실패하면 Inventory를 부르지 않는다.
 * 2. 트랜잭션 밖에서 Inventory 재고 반영 (재고 부족 409 INSUFFICIENT_STOCK, 그 밖의 실패 503)
 * 3. 쓰기 트랜잭션: 발주를 다시 읽어 version이 1과 같은지 확인하고(다르면 409 VERSION_CONFLICT) 상태를 바꾼다.
 *    커밋 시점 @Version 충돌도 409 VERSION_CONFLICT (SalesExceptionHandler)
 *
 * 3이 실패하면 재고만 반영되고 발주 상태는 그대로 남을 수 있다. 12/15 결정대로 MVP에서는 보상(재고 되돌리기)을 하지 않는다.
 * Inventory는 발주 ID로 멱등 처리하므로, 사용자가 같은 발주를 다시 승인(또는 도착 확인)하면
 * 재고는 다시 바뀌지 않고 처음 결과로 200을 받은 뒤 발주 상태만 맞춰진다.
 * 단, 그사이 다른 사용자가 발주를 반려하거나 취소하면 반영된 재고는 수동 조정이 필요하다.
 */
@Service
public class SalesOrderStockTransitionService {

    private final SalesOrderRepository salesOrderRepository;
    private final SalesOrderStockWriter salesOrderStockWriter;
    private final Clock clock;
    private final TransactionTemplate readTransaction;
    private final TransactionTemplate writeTransaction;

    public SalesOrderStockTransitionService(SalesOrderRepository salesOrderRepository,
                                            SalesOrderStockWriter salesOrderStockWriter,
                                            Clock clock,
                                            PlatformTransactionManager transactionManager) {
        this.salesOrderRepository = salesOrderRepository;
        this.salesOrderStockWriter = salesOrderStockWriter;
        this.clock = clock;
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setReadOnly(true);
        this.writeTransaction = new TransactionTemplate(transactionManager);
    }

    public SalesOrderSummary approve(Long salesOrderId, ApproveSalesOrderRequest request, SalesUser user) {
        Instant now = clock.instant();
        Snapshot snapshot = check(salesOrderId, request.version(), SalesOrderAction.APPROVE, user, order -> {
        });
        salesOrderStockWriter.ship(snapshot.stockRequest(snapshot.shippingWarehouseId(), user, null));
        return transit(salesOrderId, snapshot.version(), user, now,
                order -> order.approve(user.toActor(), now));
    }

    public SalesOrderSummary receive(Long salesOrderId, ReceiveSalesOrderRequest request, SalesUser user) {
        Instant now = clock.instant();
        Snapshot snapshot = check(salesOrderId, request.version(), SalesOrderAction.RECEIVE, user,
                order -> validateArrivalDate(order, request.arrivalDate(), now));
        salesOrderStockWriter.receive(snapshot.stockRequest(snapshot.branchWarehouseId(), user, request.arrivalMemo()));
        return transit(salesOrderId, snapshot.version(), user, now,
                order -> order.receive(user.toActor(), request.arrivalDate(), request.arrivalMemo(), now));
    }

    // 1단계: 공통 확인, 상태 사전 확인, 동작별 추가 확인 후 스냅샷
    private Snapshot check(Long salesOrderId, Long version, SalesOrderAction action, SalesUser user,
                           Consumer<SalesOrder> extraCheck) {
        return readTransaction.execute(status -> {
            SalesOrder order = SalesOrderChangeGuard.load(salesOrderRepository, salesOrderId, version, action, user);
            if (!SalesOrderActionPolicy.statusAllows(action, order.getStatus())) {
                throw new SalesException(SalesErrorCode.INVALID_STATUS);
            }
            extraCheck.accept(order);
            return Snapshot.of(order);
        });
    }

    // 3단계: 1단계 이후 아무도 바꾸지 않았을 때만 상태를 바꾼다.
    private SalesOrderSummary transit(Long salesOrderId, Long expectedVersion, SalesUser user, Instant now,
                                      Consumer<SalesOrder> transition) {
        return writeTransaction.execute(status -> {
            SalesOrder order = salesOrderRepository.findWithLinesById(salesOrderId)
                    .orElseThrow(() -> new SalesException(SalesErrorCode.SALES_ORDER_NOT_FOUND));
            if (!Objects.equals(order.getVersion(), expectedVersion)) {
                throw new SalesException(SalesErrorCode.VERSION_CONFLICT);
            }
            transition.accept(order);
            return SalesOrderSummary.from(order, user, BusinessTime.dateOf(now));
        });
    }

    // 도착일은 한국 날짜 기준 승인일부터 오늘까지
    private static void validateArrivalDate(SalesOrder order, LocalDate arrivalDate, Instant now) {
        LocalDate approvedDate = BusinessTime.dateOf(order.getApprovedAt());
        LocalDate today = BusinessTime.dateOf(now);
        if (arrivalDate.isBefore(approvedDate) || arrivalDate.isAfter(today)) {
            throw new SalesException(SalesErrorCode.ARRIVAL_DATE_OUT_OF_RANGE);
        }
    }

    private record Snapshot(
            Long id,
            String orderNumber,
            Long version,
            Long shippingWarehouseId,
            Long branchWarehouseId,
            List<SalesOrderStockRequest.Line> lines
    ) {

        static Snapshot of(SalesOrder order) {
            List<SalesOrderStockRequest.Line> lines = order.getLines().stream()
                    .sorted(Comparator.comparing(SalesOrderLine::getLineNumber))
                    .map(line -> new SalesOrderStockRequest.Line(line.getLineNumber(), line.getItemId(), line.getQuantity()))
                    .toList();
            return new Snapshot(order.getId(), order.getOrderNumber(), order.getVersion(),
                    order.getShippingWarehouseId(), order.getBranchWarehouseId(), lines);
        }

        SalesOrderStockRequest stockRequest(Long warehouseId, SalesUser user, String memo) {
            return new SalesOrderStockRequest(id, orderNumber, warehouseId, user.userId(), memo, lines);
        }
    }
}
