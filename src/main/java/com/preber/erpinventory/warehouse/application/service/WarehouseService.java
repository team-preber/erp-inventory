package com.preber.erpinventory.warehouse.application.service;

import com.preber.erpcommon.redis.lock.DistributedLock;
import com.preber.erpcommon.web.request.PageRequestFactory;
import com.preber.erpcommon.web.request.SortParser;
import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseCreateRequest;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseSearchRequest;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseStatusUpdateRequest;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseUpdateRequest;
import com.preber.erpinventory.warehouse.api.dto.response.WarehouseInternalResponse;
import com.preber.erpinventory.warehouse.api.dto.response.WarehouseResponse;
import com.preber.erpinventory.warehouse.api.dto.response.WarehouseSummaryResponse;
import com.preber.erpinventory.warehouse.application.event.WarehouseActiveChanged;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseSearchCondition;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseSortField;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import com.preber.erpinventory.warehouse.infra.client.procurement.ProcurementClient;
import com.preber.erpinventory.warehouse.infra.client.procurement.dto.response.PurchaseOrderInProgressResponse;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WarehouseService {

    private final WarehouseRepository warehouseRepository;
    private final ProcurementClient procurementClient;
    private final ApplicationEventPublisher eventPublisher;

    public PageResponse<WarehouseSummaryResponse> getWarehouses(WarehouseSearchRequest request) {
        SortSpec<WarehouseSortField> sort =
                SortParser.parse(request.sort(), WarehouseSortField.class, WarehouseSortField.CODE);
        PageRequest page = PageRequestFactory.of(request.page(), request.size());
        WarehouseSearchCondition condition = new WarehouseSearchCondition(
                request.keyword(), request.type(), request.active(), request.supplyWarehouseId());

        Page<WarehouseSummaryResponse> warehouses = warehouseRepository.search(condition, sort, page)
                .map(WarehouseSummaryResponse::from);

        return PageResponse.from(warehouses);
    }

    // HQ 상세에만 담당 지점 창고 수(활성, 비활성 포함)를 넣는다.
    public WarehouseResponse getWarehouse(Long warehouseId) {
        Warehouse warehouse = findWarehouse(warehouseId);
        if (!warehouse.isHq()) {
            return WarehouseResponse.of(warehouse, null);
        }
        return WarehouseResponse.of(warehouse, warehouseRepository.countBySupplyWarehouse_Id(warehouseId));
    }

    // 서비스 간 조회용. 비활성 창고와 유형에 관계없이 반환한다.
    public WarehouseInternalResponse getWarehouseForInternal(Long warehouseId) {
        return WarehouseInternalResponse.from(findWarehouse(warehouseId));
    }

    // 지점 역할이면 인증 정보의 창고 ID에 해당하는 BRANCH 창고를 비활성이어도 반환한다.
    // 창고가 없거나 HQ 창고이면 소속 창고를 찾지 못한 것으로 본다.
    // 본사 역할(ADMIN, HQ_MANAGER, HQ_STAFF)은 창고에 소속되지 않으므로 null을 반환한다.
    public WarehouseSummaryResponse getMyWarehouse(boolean branchUser, Long warehouseId) {
        if (!branchUser) {
            return null;
        }
        if (warehouseId == null) {
            throw new WarehouseException(WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND);
        }
        return warehouseRepository.findById(warehouseId)
                .filter(warehouse -> warehouse.getType() == WarehouseType.BRANCH)
                .map(WarehouseSummaryResponse::from)
                .orElseThrow(() -> new WarehouseException(WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND));
    }

    // 코드는 유형별 시퀀스로 발급하므로 동시 등록에도 겹치지 않는다. DB UNIQUE는 최종 방어선이다.
    @Transactional
    public WarehouseSummaryResponse createWarehouse(WarehouseCreateRequest request) {
        Warehouse supplyWarehouse = findSupplyWarehouse(request.supplyWarehouseId());
        Warehouse warehouse = Warehouse.builder()
                .code(request.type().codeOf(nextCodeSequence(request.type())))
                .name(request.name())
                .type(request.type())
                .supplyWarehouse(supplyWarehouse)
                .address(request.address())
                .build();

        warehouseRepository.save(warehouse);
        return WarehouseSummaryResponse.from(warehouse);
    }

    @Transactional
    public WarehouseSummaryResponse updateWarehouse(Long warehouseId, WarehouseUpdateRequest request) {
        Warehouse warehouse = findWarehouseForUpdate(warehouseId);
        validateSupplyWarehouseType(warehouse.getType(), request.supplyWarehouseId());
        Warehouse supplyWarehouse = findSupplyWarehouse(request.supplyWarehouseId());

        warehouse.update(request.name(), supplyWarehouse, request.address());
        warehouseRepository.flush();
        return WarehouseSummaryResponse.from(warehouse);
    }

    // 같은 상태로 다시 요청해도 성공한다. 재고가 남아 있어도 비활성화할 수 있다.
    // HQ를 비활성화할 때만 담당 지점, 남은 활성 HQ, 진행 중 구매 주문을 확인한다. 구매 주문은 HQ에만 납품되므로 BRANCH는 확인하지 않는다.
    @Transactional
    public WarehouseSummaryResponse changeWarehouseStatus(Long warehouseId, WarehouseStatusUpdateRequest request) {
        WarehouseType type = warehouseRepository.findTypeById(warehouseId)
                .orElseThrow(() -> new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));
        Warehouse warehouse = switch (type) {
            case HQ -> lockHqForStatusChange(warehouseId, request.active());
            case BRANCH -> lockBranchForStatusChange(warehouseId, request.active());
        };

        if (warehouse.isActive() != request.active()) {
            // 창고 활성 여부가 커밋되면 캐시한 전사 재고 건수를 지우게 한다.
            eventPublisher.publishEvent(new WarehouseActiveChanged(warehouseId));
        }
        warehouse.changeActive(request.active());
        warehouseRepository.flush();
        return WarehouseSummaryResponse.from(warehouse);
    }

    // Procurement의 구매 주문 등록과 같은 창고 락을 잡아, 진행 중 주문을 확인한 뒤 커밋할 때까지 새 주문이 생기지 않게 한다.
    // 키는 Procurement의 PurchaseOrderLockedCreator와 같아야 한다. 바꾸면 두 서비스를 함께 바꾼다.
    @DistributedLock(key = "'erp-inventory:lock:warehouse:' + #warehouseId", waitTime = 3)
    @Transactional
    public WarehouseSummaryResponse deactivateHqWarehouse(Long warehouseId) {
        return changeWarehouseStatus(warehouseId, new WarehouseStatusUpdateRequest(false));
    }

    // HQ 상태 변경은 모든 HQ를 id 순서로 잠가 서로 직렬화한다.
    // 남은 활성 HQ 수를 세고 커밋할 때까지 다른 HQ가 비활성화되거나, 이 HQ에 지점이 붙지 않는다.
    private Warehouse lockHqForStatusChange(Long warehouseId, boolean active) {
        List<Warehouse> hqs = warehouseRepository.findAllByTypeForUpdate(WarehouseType.HQ);
        Warehouse hq = hqs.stream()
                .filter(warehouse -> warehouse.getId().equals(warehouseId))
                .findFirst()
                .orElseThrow(() -> new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));
        if (!active && hq.isActive()) {
            validateHqDeactivatable(hq, hqs);
        }
        return hq;
    }

    // 재활성화할 지점의 공급 HQ에 공유 락을 걸어, 검증한 뒤 커밋할 때까지 그 HQ가 비활성화되지 않게 한다.
    private Warehouse lockBranchForStatusChange(Long warehouseId, boolean active) {
        Warehouse branch = findWarehouseForUpdate(warehouseId);
        if (active) {
            warehouseRepository.findByIdForShare(branch.getSupplyWarehouse().getId());
        }
        return branch;
    }

    private Warehouse findWarehouse(Long warehouseId) {
        return warehouseRepository.findById(warehouseId)
                .orElseThrow(() -> new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));
    }

    private Warehouse findWarehouseForUpdate(Long warehouseId) {
        return warehouseRepository.findByIdForUpdate(warehouseId)
                .orElseThrow(() -> new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));
    }

    // 공급 창고를 잠그기 전에 관계 유형을 확인한다. 정상 요청은 지점 다음 HQ 순서로 잠그는데,
    // 잘못된 요청이 HQ 다음 다른 창고 순서로 잠그면 HQ 상태 변경이나 지점 수정과 교착할 수 있다.
    // 유형은 바뀌지 않으므로 잠금 없이 읽는다. 활성 여부는 공유 락으로 읽은 뒤 Warehouse가 검증한다.
    private void validateSupplyWarehouseType(WarehouseType type, Long supplyWarehouseId) {
        if (supplyWarehouseId == null) {
            return;
        }
        WarehouseType supplyType = warehouseRepository.findTypeById(supplyWarehouseId)
                .orElseThrow(() -> new WarehouseException(WarehouseErrorCode.SUPPLY_WAREHOUSE_NOT_FOUND));
        type.validateSupplyType(supplyType);
    }

    // 요청에 담당 공급 창고가 없으면 null. 관계 규칙(유형, 활성)은 Warehouse가 검증한다.
    // 공유 락으로 읽어, 검증한 뒤 커밋할 때까지 공급 HQ가 비활성화되지 않게 한다.
    private Warehouse findSupplyWarehouse(Long supplyWarehouseId) {
        if (supplyWarehouseId == null) {
            return null;
        }
        return warehouseRepository.findByIdForShare(supplyWarehouseId)
                .orElseThrow(() -> new WarehouseException(WarehouseErrorCode.SUPPLY_WAREHOUSE_NOT_FOUND));
    }

    private long nextCodeSequence(WarehouseType type) {
        return switch (type) {
            case HQ -> warehouseRepository.nextHqCodeSequence();
            case BRANCH -> warehouseRepository.nextBranchCodeSequence();
        };
    }

    private void validateHqDeactivatable(Warehouse warehouse, List<Warehouse> lockedHqs) {
        if (warehouseRepository.existsBySupplyWarehouse_IdAndActiveTrue(warehouse.getId())) {
            throw new WarehouseException(WarehouseErrorCode.WAREHOUSE_HAS_ACTIVE_BRANCHES);
        }
        if (lockedHqs.stream().filter(Warehouse::isActive).count() <= 1) {
            throw new WarehouseException(WarehouseErrorCode.LAST_ACTIVE_HQ_WAREHOUSE);
        }
        if (hasInProgressPurchaseOrders(warehouse.getId())) {
            throw new WarehouseException(WarehouseErrorCode.WAREHOUSE_HAS_IN_PROGRESS_PURCHASE_ORDERS);
        }
    }

    // Procurement에 진행 중 구매 주문이 있는지 묻는다. 조회만 하므로 실패해도 되돌릴 원격 작업이 없다.
    // 응답을 받지 못하면 주문이 없다고 가정하지 않고 비활성화를 막는다.
    private boolean hasInProgressPurchaseOrders(Long warehouseId) {
        ErpResponse<PurchaseOrderInProgressResponse> response;
        try {
            response = procurementClient.getInProgress(warehouseId);
        } catch (FeignException exception) {
            log.warn("진행 중 구매 주문 조회에 실패했습니다. warehouseId={}", warehouseId, exception);
            throw new WarehouseException(WarehouseErrorCode.PURCHASE_ORDER_CHECK_UNAVAILABLE);
        } catch (CallNotPermittedException exception) {
            log.warn("진행 중 구매 주문 조회가 차단됐습니다. warehouseId={}, reason={}", warehouseId, exception.getMessage());
            throw new WarehouseException(WarehouseErrorCode.PURCHASE_ORDER_CHECK_UNAVAILABLE);
        }
        if (response == null || response.getData() == null || response.getData().inProgress() == null) {
            throw new WarehouseException(WarehouseErrorCode.PURCHASE_ORDER_CHECK_UNAVAILABLE);
        }
        return response.getData().inProgress();
    }
}
