package com.preber.erpinventory.warehouse.application.service;

import static com.preber.erpinventory.support.CircuitBreakerFixture.callNotPermitted;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branchWithId;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hqWithId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.web.exception.CommonErrorCode;
import com.preber.erpcommon.web.exception.CommonException;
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
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseSearchCondition;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseSortField;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import com.preber.erpinventory.warehouse.infra.client.procurement.ProcurementClient;
import com.preber.erpinventory.warehouse.infra.client.procurement.dto.response.PurchaseOrderInProgressResponse;
import feign.Request;
import feign.RetryableException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

@ExtendWith(MockitoExtension.class)
class WarehouseServiceTest {

    @Mock
    private WarehouseRepository warehouseRepository;

    @Mock
    private ProcurementClient procurementClient;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private WarehouseService warehouseService;

    private final Warehouse seoul = hqWithId(1L, "WH-HQ-001", "서울 창고");
    private final Warehouse gangnam = branchWithId(10L, "WH-BR-001", "강남지점", seoul);

    private static void assertErrorCode(Throwable thrown, WarehouseErrorCode errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(WarehouseException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    @Nested
    @DisplayName("창고 목록 조회")
    class GetWarehouses {

        @Test
        @DisplayName("검색 조건과 정렬, 페이지를 Repository에 넘기고 페이지 응답으로 감싼다")
        void searchesWithConditionSortAndPage() {
            given(warehouseRepository.search(any(), any(), any()))
                    .willReturn(new PageImpl<>(List.of(gangnam), PageRequest.of(1, 20), 21));

            PageResponse<WarehouseSummaryResponse> result = warehouseService.getWarehouses(
                    new WarehouseSearchRequest("강남", WarehouseType.BRANCH, true, 1L, 1, 20, "name,desc"));

            ArgumentCaptor<WarehouseSearchCondition> condition = ArgumentCaptor.forClass(WarehouseSearchCondition.class);
            ArgumentCaptor<SortSpec<WarehouseSortField>> sort = ArgumentCaptor.captor();
            ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
            verify(warehouseRepository).search(condition.capture(), sort.capture(), page.capture());
            assertThat(condition.getValue())
                    .isEqualTo(new WarehouseSearchCondition("강남", WarehouseType.BRANCH, true, 1L));
            assertThat(sort.getValue()).isEqualTo(new SortSpec<>(WarehouseSortField.NAME, Sort.Direction.DESC));
            assertThat(page.getValue()).isEqualTo(PageRequest.of(1, 20));

            assertThat(result.getContent()).extracting(WarehouseSummaryResponse::code).containsExactly("WH-BR-001");
            assertThat(result.getContent().getFirst().supplyWarehouseName()).isEqualTo("서울 창고");
            assertThat(result.getTotalElements()).isEqualTo(21);
        }

        @Test
        @DisplayName("정렬을 생략하면 코드 오름차순, 페이지를 생략하면 0페이지 10건이다")
        void usesDefaults() {
            given(warehouseRepository.search(any(), any(), any())).willReturn(new PageImpl<>(List.of()));

            warehouseService.getWarehouses(new WarehouseSearchRequest(null, null, null, null, null, null, null));

            verify(warehouseRepository).search(
                    new WarehouseSearchCondition(null, null, null, null),
                    new SortSpec<>(WarehouseSortField.CODE, Sort.Direction.ASC),
                    PageRequest.of(0, 10));
        }

        @Test
        @DisplayName("허용하지 않는 정렬 필드는 SORT_NOT_ALLOWED이고 조회하지 않는다")
        void rejectsUnknownSortField() {
            Throwable thrown = catchThrowable(() -> warehouseService.getWarehouses(
                    new WarehouseSearchRequest(null, null, null, null, null, null, "supplyWarehouseName,asc")));

            assertThat(thrown).isInstanceOfSatisfying(CommonException.class,
                    exception -> assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.SORT_NOT_ALLOWED));
            verifyNoInteractions(warehouseRepository);
        }
    }

    @Nested
    @DisplayName("창고 상세 조회")
    class GetWarehouse {

        @Test
        @DisplayName("HQ 상세에는 담당 지점 창고 수를 넣는다")
        void includesBranchCountForHq() {
            given(warehouseRepository.findById(1L)).willReturn(Optional.of(seoul));
            given(warehouseRepository.countBySupplyWarehouse_Id(1L)).willReturn(37L);

            WarehouseResponse result = warehouseService.getWarehouse(1L);

            assertThat(result.code()).isEqualTo("WH-HQ-001");
            assertThat(result.supplyWarehouseId()).isNull();
            assertThat(result.branchCount()).isEqualTo(37L);
        }

        @Test
        @DisplayName("BRANCH 상세에는 담당 공급 창고를 넣고 지점 수는 세지 않는다")
        void includesSupplyWarehouseForBranch() {
            given(warehouseRepository.findById(10L)).willReturn(Optional.of(gangnam));

            WarehouseResponse result = warehouseService.getWarehouse(10L);

            assertThat(result.supplyWarehouseId()).isEqualTo(1L);
            assertThat(result.supplyWarehouseCode()).isEqualTo("WH-HQ-001");
            assertThat(result.supplyWarehouseName()).isEqualTo("서울 창고");
            assertThat(result.branchCount()).isNull();
            verify(warehouseRepository, never()).countBySupplyWarehouse_Id(any());
        }

        @Test
        @DisplayName("창고가 없으면 WAREHOUSE_NOT_FOUND")
        void throwsWhenMissing() {
            given(warehouseRepository.findById(99L)).willReturn(Optional.empty());

            assertErrorCode(catchThrowable(() -> warehouseService.getWarehouse(99L)),
                    WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("내부용 창고 단건 조회")
    class GetWarehouseForInternal {

        @Test
        @DisplayName("비활성 지점 창고도 id, 코드, 이름, 유형, 담당 공급 창고 ID와 이름, 활성 여부로 매핑한다")
        void mapsInactiveBranchWarehouse() {
            gangnam.changeActive(false);
            given(warehouseRepository.findById(10L)).willReturn(Optional.of(gangnam));

            WarehouseInternalResponse result = warehouseService.getWarehouseForInternal(10L);

            assertThat(result).isEqualTo(new WarehouseInternalResponse(
                    10L, "WH-BR-001", "강남지점", WarehouseType.BRANCH, 1L, "서울 창고", false));
        }

        @Test
        @DisplayName("권역 창고는 담당 공급 창고 ID와 이름이 null이다")
        void mapsHqWarehouseWithoutSupply() {
            given(warehouseRepository.findById(1L)).willReturn(Optional.of(seoul));

            WarehouseInternalResponse result = warehouseService.getWarehouseForInternal(1L);

            assertThat(result).isEqualTo(new WarehouseInternalResponse(
                    1L, "WH-HQ-001", "서울 창고", WarehouseType.HQ, null, null, true));
        }

        @Test
        @DisplayName("창고가 없으면 WAREHOUSE_NOT_FOUND")
        void throwsWhenNotFound() {
            given(warehouseRepository.findById(99L)).willReturn(Optional.empty());

            assertErrorCode(catchThrowable(() -> warehouseService.getWarehouseForInternal(99L)),
                    WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("내 소속 창고 조회")
    class GetMyWarehouse {

        @Test
        @DisplayName("지점 사용자는 창고 ID에 해당하는 BRANCH 창고를 받는다")
        void returnsBranchWarehouse() {
            given(warehouseRepository.findById(10L)).willReturn(Optional.of(gangnam));

            WarehouseSummaryResponse result = warehouseService.getMyWarehouse(true, 10L);

            assertThat(result.id()).isEqualTo(10L);
        }

        @Test
        @DisplayName("본사 사용자는 null을 받고 조회하지 않는다")
        void returnsNullForHqUser() {
            assertThat(warehouseService.getMyWarehouse(false, null)).isNull();
            verifyNoInteractions(warehouseRepository);
        }

        @Test
        @DisplayName("지점 사용자의 창고 ID가 없으면 BRANCH_WAREHOUSE_NOT_FOUND")
        void throwsWhenWarehouseIdMissing() {
            assertErrorCode(catchThrowable(() -> warehouseService.getMyWarehouse(true, null)),
                    WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND);
            verifyNoInteractions(warehouseRepository);
        }

        @Test
        @DisplayName("해당 ID의 창고가 없으면 BRANCH_WAREHOUSE_NOT_FOUND")
        void throwsWhenWarehouseMissing() {
            given(warehouseRepository.findById(99L)).willReturn(Optional.empty());

            assertErrorCode(catchThrowable(() -> warehouseService.getMyWarehouse(true, 99L)),
                    WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND);
        }

        @Test
        @DisplayName("창고 ID가 HQ 창고이면 BRANCH_WAREHOUSE_NOT_FOUND")
        void throwsWhenWarehouseIsHq() {
            given(warehouseRepository.findById(1L)).willReturn(Optional.of(seoul));

            assertErrorCode(catchThrowable(() -> warehouseService.getMyWarehouse(true, 1L)),
                    WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("창고 등록")
    class CreateWarehouse {

        @Test
        @DisplayName("HQ는 HQ 시퀀스로 코드를 발급해 활성 상태로 저장한다")
        void createsHqWithHqSequence() {
            given(warehouseRepository.nextHqCodeSequence()).willReturn(7L);

            WarehouseSummaryResponse result = warehouseService.createWarehouse(
                    new WarehouseCreateRequest("부산 창고", WarehouseType.HQ, null, "부산광역시"));

            ArgumentCaptor<Warehouse> saved = ArgumentCaptor.forClass(Warehouse.class);
            verify(warehouseRepository).save(saved.capture());
            assertThat(saved.getValue().getCode()).isEqualTo("WH-HQ-007");
            assertThat(saved.getValue().isActive()).isTrue();
            assertThat(result.code()).isEqualTo("WH-HQ-007");
            assertThat(result.supplyWarehouseId()).isNull();
            verify(warehouseRepository, never()).nextBranchCodeSequence();
        }

        @Test
        @DisplayName("BRANCH는 BRANCH 시퀀스로 코드를 발급하고 담당 공급 창고를 연결한다")
        void createsBranchWithSupplyWarehouse() {
            given(warehouseRepository.findByIdForShare(1L)).willReturn(Optional.of(seoul));
            given(warehouseRepository.nextBranchCodeSequence()).willReturn(81L);

            WarehouseSummaryResponse result = warehouseService.createWarehouse(
                    new WarehouseCreateRequest("서대문지점", WarehouseType.BRANCH, 1L, null));

            assertThat(result.code()).isEqualTo("WH-BR-081");
            assertThat(result.supplyWarehouseId()).isEqualTo(1L);
            assertThat(result.supplyWarehouseName()).isEqualTo("서울 창고");
        }

        @Test
        @DisplayName("담당 공급 창고가 없으면 SUPPLY_WAREHOUSE_NOT_FOUND이고 코드를 발급하지 않는다")
        void throwsWhenSupplyWarehouseMissing() {
            given(warehouseRepository.findByIdForShare(99L)).willReturn(Optional.empty());

            Throwable thrown = catchThrowable(() -> warehouseService.createWarehouse(
                    new WarehouseCreateRequest("서대문지점", WarehouseType.BRANCH, 99L, null)));

            assertErrorCode(thrown, WarehouseErrorCode.SUPPLY_WAREHOUSE_NOT_FOUND);
            verify(warehouseRepository, never()).nextBranchCodeSequence();
            verify(warehouseRepository, never()).save(any());
        }

        @Test
        @DisplayName("관계 규칙을 어기면 저장하지 않는다")
        void doesNotSaveInvalidWarehouse() {
            given(warehouseRepository.nextBranchCodeSequence()).willReturn(1L);

            Throwable thrown = catchThrowable(() -> warehouseService.createWarehouse(
                    new WarehouseCreateRequest("서대문지점", WarehouseType.BRANCH, null, null)));

            assertErrorCode(thrown, WarehouseErrorCode.INVALID_SUPPLY_WAREHOUSE);
            verify(warehouseRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("창고 수정")
    class UpdateWarehouse {

        @Test
        @DisplayName("이름, 주소, 담당 공급 창고를 바꾼다")
        void updatesWarehouse() {
            Warehouse busan = hqWithId(2L, "WH-HQ-002", "부산 창고");
            given(warehouseRepository.findByIdForUpdate(10L)).willReturn(Optional.of(gangnam));
            given(warehouseRepository.findTypeById(2L)).willReturn(Optional.of(WarehouseType.HQ));
            given(warehouseRepository.findByIdForShare(2L)).willReturn(Optional.of(busan));

            WarehouseSummaryResponse result = warehouseService.updateWarehouse(10L,
                    new WarehouseUpdateRequest("강남 1지점", 2L, null));

            assertThat(result.name()).isEqualTo("강남 1지점");
            assertThat(result.address()).isNull();
            assertThat(result.supplyWarehouseId()).isEqualTo(2L);
            verify(warehouseRepository).flush();
        }

        @Test
        @DisplayName("HQ에 담당 공급 창고를 지정하면 공급 창고를 잠그지 않고 INVALID_SUPPLY_WAREHOUSE")
        void rejectsSupplyForHqBeforeLocking() {
            given(warehouseRepository.findByIdForUpdate(1L)).willReturn(Optional.of(seoul));
            given(warehouseRepository.findTypeById(2L)).willReturn(Optional.of(WarehouseType.HQ));

            assertErrorCode(catchThrowable(() -> warehouseService.updateWarehouse(1L,
                    new WarehouseUpdateRequest("서울 창고", 2L, null))), WarehouseErrorCode.INVALID_SUPPLY_WAREHOUSE);
            verify(warehouseRepository, never()).findByIdForShare(any());
        }

        @Test
        @DisplayName("BRANCH의 담당 공급 창고가 HQ가 아니면 공급 창고를 잠그지 않고 INVALID_SUPPLY_WAREHOUSE")
        void rejectsNonHqSupplyBeforeLocking() {
            given(warehouseRepository.findByIdForUpdate(10L)).willReturn(Optional.of(gangnam));
            given(warehouseRepository.findTypeById(11L)).willReturn(Optional.of(WarehouseType.BRANCH));

            assertErrorCode(catchThrowable(() -> warehouseService.updateWarehouse(10L,
                    new WarehouseUpdateRequest("강남지점", 11L, null))), WarehouseErrorCode.INVALID_SUPPLY_WAREHOUSE);
            verify(warehouseRepository, never()).findByIdForShare(any());
        }

        @Test
        @DisplayName("담당 공급 창고가 없으면 SUPPLY_WAREHOUSE_NOT_FOUND")
        void throwsWhenSupplyMissing() {
            given(warehouseRepository.findByIdForUpdate(10L)).willReturn(Optional.of(gangnam));
            given(warehouseRepository.findTypeById(99L)).willReturn(Optional.empty());

            assertErrorCode(catchThrowable(() -> warehouseService.updateWarehouse(10L,
                    new WarehouseUpdateRequest("강남지점", 99L, null))), WarehouseErrorCode.SUPPLY_WAREHOUSE_NOT_FOUND);
            verify(warehouseRepository, never()).findByIdForShare(any());
        }

        @Test
        @DisplayName("창고가 없으면 WAREHOUSE_NOT_FOUND")
        void throwsWhenMissing() {
            given(warehouseRepository.findByIdForUpdate(99L)).willReturn(Optional.empty());

            assertErrorCode(catchThrowable(() -> warehouseService.updateWarehouse(99L,
                    new WarehouseUpdateRequest("이름", null, null))), WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("창고 활성 상태 변경")
    class ChangeWarehouseStatus {

        private final Warehouse busan = hqWithId(2L, "WH-HQ-002", "부산 창고");

        private void givenHqs(List<Warehouse> hqs) {
            given(warehouseRepository.findTypeById(1L)).willReturn(Optional.of(WarehouseType.HQ));
            given(warehouseRepository.findAllByTypeForUpdate(WarehouseType.HQ)).willReturn(hqs);
        }

        private void givenDeactivatableHq() {
            givenHqs(List.of(seoul, busan));
            given(warehouseRepository.existsBySupplyWarehouse_IdAndActiveTrue(1L)).willReturn(false);
        }

        private void givenBranch() {
            given(warehouseRepository.findTypeById(10L)).willReturn(Optional.of(WarehouseType.BRANCH));
            given(warehouseRepository.findByIdForUpdate(10L)).willReturn(Optional.of(gangnam));
        }

        private static ErpResponse<PurchaseOrderInProgressResponse> inProgress(boolean inProgress) {
            return ErpResponse.ok(new PurchaseOrderInProgressResponse(1L, inProgress));
        }

        @Test
        @DisplayName("활성 지점, 진행 중 구매 주문이 없고 다른 활성 HQ가 있으면 HQ를 비활성화한다")
        void deactivatesHq() {
            givenDeactivatableHq();
            given(procurementClient.getInProgress(1L)).willReturn(inProgress(false));

            WarehouseSummaryResponse result =
                    warehouseService.changeWarehouseStatus(1L, new WarehouseStatusUpdateRequest(false));

            assertThat(result.active()).isFalse();
            assertThat(seoul.isActive()).isFalse();
        }

        @Test
        @DisplayName("진행 중 구매 주문이 있는 HQ는 WAREHOUSE_HAS_IN_PROGRESS_PURCHASE_ORDERS")
        void rejectsHqWithInProgressPurchaseOrders() {
            givenDeactivatableHq();
            given(procurementClient.getInProgress(1L)).willReturn(inProgress(true));

            Throwable thrown = catchThrowable(() ->
                    warehouseService.changeWarehouseStatus(1L, new WarehouseStatusUpdateRequest(false)));

            assertErrorCode(thrown, WarehouseErrorCode.WAREHOUSE_HAS_IN_PROGRESS_PURCHASE_ORDERS);
            assertThat(seoul.isActive()).isTrue();
        }

        @Test
        @DisplayName("Procurement 호출이 실패하면 PURCHASE_ORDER_CHECK_UNAVAILABLE이고 비활성화하지 않는다")
        void rejectsWhenProcurementFails() {
            givenDeactivatableHq();
            Request request = Request.create(Request.HttpMethod.GET, "/internal/v1/purchase-orders/in-progress",
                    Map.of(), null, StandardCharsets.UTF_8, null);
            given(procurementClient.getInProgress(1L))
                    .willThrow(new RetryableException(-1, "Connection refused", Request.HttpMethod.GET, (Long) null, request));

            Throwable thrown = catchThrowable(() ->
                    warehouseService.changeWarehouseStatus(1L, new WarehouseStatusUpdateRequest(false)));

            assertErrorCode(thrown, WarehouseErrorCode.PURCHASE_ORDER_CHECK_UNAVAILABLE);
            assertThat(seoul.isActive()).isTrue();
        }

        @Test
        @DisplayName("서킷 브레이커가 차단해도 PURCHASE_ORDER_CHECK_UNAVAILABLE이고 비활성화하지 않는다")
        void rejectsWhenProcurementIsBlocked() {
            givenDeactivatableHq();
            given(procurementClient.getInProgress(1L)).willThrow(callNotPermitted());

            Throwable thrown = catchThrowable(() ->
                    warehouseService.changeWarehouseStatus(1L, new WarehouseStatusUpdateRequest(false)));

            assertErrorCode(thrown, WarehouseErrorCode.PURCHASE_ORDER_CHECK_UNAVAILABLE);
            assertThat(seoul.isActive()).isTrue();
        }

        @Test
        @DisplayName("Procurement 응답에 data가 없으면 PURCHASE_ORDER_CHECK_UNAVAILABLE")
        void rejectsWhenProcurementReturnsNoData() {
            givenDeactivatableHq();
            given(procurementClient.getInProgress(1L)).willReturn(ErpResponse.ok(null));

            Throwable thrown = catchThrowable(() ->
                    warehouseService.changeWarehouseStatus(1L, new WarehouseStatusUpdateRequest(false)));

            assertErrorCode(thrown, WarehouseErrorCode.PURCHASE_ORDER_CHECK_UNAVAILABLE);
        }

        @Test
        @DisplayName("Procurement 응답에 진행 중 여부가 없으면 PURCHASE_ORDER_CHECK_UNAVAILABLE이고 비활성화하지 않는다")
        void rejectsWhenProcurementOmitsInProgress() {
            givenDeactivatableHq();
            given(procurementClient.getInProgress(1L))
                    .willReturn(ErpResponse.ok(new PurchaseOrderInProgressResponse(1L, null)));

            Throwable thrown = catchThrowable(() ->
                    warehouseService.changeWarehouseStatus(1L, new WarehouseStatusUpdateRequest(false)));

            assertErrorCode(thrown, WarehouseErrorCode.PURCHASE_ORDER_CHECK_UNAVAILABLE);
            assertThat(seoul.isActive()).isTrue();
        }

        @Test
        @DisplayName("활성 지점이나 마지막 HQ 규칙에 걸리면 Procurement를 호출하지 않는다")
        void checksLocalRulesFirst() {
            givenHqs(List.of(seoul, busan));
            given(warehouseRepository.existsBySupplyWarehouse_IdAndActiveTrue(1L)).willReturn(true);

            catchThrowable(() -> warehouseService.changeWarehouseStatus(1L, new WarehouseStatusUpdateRequest(false)));

            verifyNoInteractions(procurementClient);
        }

        @Test
        @DisplayName("활성 지점이 담당 공급 창고로 둔 HQ는 WAREHOUSE_HAS_ACTIVE_BRANCHES")
        void rejectsHqWithActiveBranches() {
            givenHqs(List.of(seoul, busan));
            given(warehouseRepository.existsBySupplyWarehouse_IdAndActiveTrue(1L)).willReturn(true);

            Throwable thrown = catchThrowable(() ->
                    warehouseService.changeWarehouseStatus(1L, new WarehouseStatusUpdateRequest(false)));

            assertErrorCode(thrown, WarehouseErrorCode.WAREHOUSE_HAS_ACTIVE_BRANCHES);
            assertThat(seoul.isActive()).isTrue();
        }

        @Test
        @DisplayName("마지막 활성 HQ는 LAST_ACTIVE_HQ_WAREHOUSE")
        void rejectsLastActiveHq() {
            busan.changeActive(false);
            givenHqs(List.of(seoul, busan));
            given(warehouseRepository.existsBySupplyWarehouse_IdAndActiveTrue(1L)).willReturn(false);

            Throwable thrown = catchThrowable(() ->
                    warehouseService.changeWarehouseStatus(1L, new WarehouseStatusUpdateRequest(false)));

            assertErrorCode(thrown, WarehouseErrorCode.LAST_ACTIVE_HQ_WAREHOUSE);
            assertThat(seoul.isActive()).isTrue();
        }

        @Test
        @DisplayName("이미 비활성인 HQ를 다시 비활성화하면 검사 없이 성공한다")
        void allowsSameStateRequest() {
            seoul.changeActive(false);
            givenHqs(List.of(seoul, busan));

            WarehouseSummaryResponse result =
                    warehouseService.changeWarehouseStatus(1L, new WarehouseStatusUpdateRequest(false));

            assertThat(result.active()).isFalse();
            verify(warehouseRepository, never()).existsBySupplyWarehouse_IdAndActiveTrue(any());
        }

        @Test
        @DisplayName("BRANCH 비활성화는 재고나 다른 창고를 확인하지 않는다")
        void deactivatesBranch() {
            givenBranch();

            WarehouseSummaryResponse result =
                    warehouseService.changeWarehouseStatus(10L, new WarehouseStatusUpdateRequest(false));

            assertThat(result.active()).isFalse();
            verify(warehouseRepository, never()).existsBySupplyWarehouse_IdAndActiveTrue(any());
            verify(warehouseRepository, never()).findAllByTypeForUpdate(any());
            verify(warehouseRepository, never()).findByIdForShare(any());
            verifyNoInteractions(procurementClient);
        }

        @Test
        @DisplayName("BRANCH를 다시 활성화할 때는 담당 공급 창고를 공유 락으로 다시 읽는다")
        void locksSupplyWarehouseWhenReactivatingBranch() {
            gangnam.changeActive(false);
            givenBranch();

            WarehouseSummaryResponse result = warehouseService.changeWarehouseStatus(10L, new WarehouseStatusUpdateRequest(true));

            assertThat(result.active()).isTrue();
            verify(warehouseRepository).findByIdForShare(1L);
        }

        @Test
        @DisplayName("창고가 없으면 WAREHOUSE_NOT_FOUND")
        void throwsWhenMissing() {
            given(warehouseRepository.findTypeById(99L)).willReturn(Optional.empty());

            assertErrorCode(catchThrowable(() -> warehouseService.changeWarehouseStatus(99L,
                    new WarehouseStatusUpdateRequest(false))), WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
        }
    }
}
