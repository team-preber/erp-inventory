package com.preber.erpinventory.stock.application.service;

import static com.preber.erpinventory.stock.domain.fixture.StockFixture.stockWithId;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.fieldOutbound;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.movement;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.withId;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branchWithId;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hqWithId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.request.StockMovementSearchRequest;
import com.preber.erpinventory.stock.api.dto.response.StockMovementResponse;
import com.preber.erpinventory.stock.api.dto.response.StockMovementSummaryResponse;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.application.user.StockActorReader;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.DailyMovementCountQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockMovementSummaryQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockMovementSearchCondition;
import com.preber.erpinventory.stock.domain.repository.StockMovementSortField;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.stock.infra.client.user.dto.response.UserResponse;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

@ExtendWith(MockitoExtension.class)
class StockMovementServiceTest {

    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(1L, Role.ADMIN, null);
    private static final AuthenticatedUser BRANCH_MANAGER = new AuthenticatedUser(2L, Role.BRANCH_MANAGER, 20L);
    private static final AuthenticatedUser BRANCH_STAFF = new AuthenticatedUser(3L, Role.BRANCH_STAFF, 20L);
    // 2026-12-14 10:00 (서울)
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-14T01:00:00Z"), ZoneOffset.UTC);

    @Mock
    private StockMovementRepository stockMovementRepository;

    @Mock
    private StockItemReader stockItemReader;

    @Mock
    private StockActorReader stockActorReader;

    private StockMovementService stockMovementService;

    private final Warehouse seoul = hqWithId(1L, "WH-HQ-001", "서울 창고");
    private final Warehouse gangnam = branchWithId(20L, "WH-BR-001", "강남지점", seoul);
    private final Stock seoulStock = stockWithId(101L, seoul, 214L, "ENG-OIL", 100, 0, 1);
    private final Stock gangnamStock = stockWithId(102L, gangnam, 215L, "BRK-PAD", 10, 0, 1);

    @BeforeEach
    void setUp() {
        stockMovementService = new StockMovementService(stockMovementRepository, stockItemReader, stockActorReader, CLOCK);
    }

    private static StockMovementSummaryQueryDto row(long id, String itemName, StockMovementType type,
                                                 StockReferenceType referenceType, long delta, Instant createdAt) {
        return new StockMovementSummaryQueryDto(id, "SKU-" + id, itemName, "서울 창고", type, referenceType, delta,
                null, createdAt);
    }

    private static ItemResponse item(long id, String sku, String name) {
        return new ItemResponse(id, sku, name, List.of("엔진"), null, "SET", 10, null, true);
    }

    private static StockMovementSearchRequest search(String keyword, WarehouseType warehouseType, Long warehouseId,
                                                     LocalDate startDate, LocalDate endDate, String sort) {
        return new StockMovementSearchRequest(keyword, null, warehouseId, warehouseType,
                List.of(StockMovementResponseType.OUTBOUND), startDate, endDate, 0, 50, sort);
    }

    private static void assertErrorCode(Throwable thrown, Enum<?> errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    @Nested
    @DisplayName("재고 이력 목록 조회")
    class GetMovements {

        private final StockMovementSummaryQueryDto first = row(402L, "엔진오일", StockMovementType.OUTBOUND,
                StockReferenceType.SALES_ORDER, -20, Instant.parse("2026-12-13T05:00:00Z"));
        private final StockMovementSummaryQueryDto second = row(403L, null, StockMovementType.OUTBOUND,
                StockReferenceType.FIELD_OUTBOUND, -1, Instant.parse("2026-12-12T16:00:00Z"));

        @Test
        @DisplayName("기간을 생략하면 오늘 포함 최근 30일, 정렬을 생략하면 기록 일시 내림차순으로 찾고 서울 날짜별 건수를 채운다")
        void usesDefaultsAndCountsByDay() {
            LocalDate day = LocalDate.of(2026, 12, 13);
            given(stockMovementRepository.search(any(), isNull(), any(), eq(PageRequest.of(0, 50))))
                    .willReturn(new PageImpl<>(List.of(first, second), PageRequest.of(0, 50), 2));
            given(stockMovementRepository.countByDays(any(), isNull(), eq(List.of(day))))
                    .willReturn(List.of(new DailyMovementCountQueryDto(day, 7)));

            PageResponse<StockMovementSummaryResponse> page =
                    stockMovementService.getMovements(search(null, WarehouseType.HQ, null, null, null, null), ADMIN);

            ArgumentCaptor<StockMovementSearchCondition> condition =
                    ArgumentCaptor.forClass(StockMovementSearchCondition.class);
            ArgumentCaptor<SortSpec<StockMovementSortField>> sort = ArgumentCaptor.captor();
            verify(stockMovementRepository).search(condition.capture(), isNull(), sort.capture(),
                    eq(PageRequest.of(0, 50)));
            assertThat(condition.getValue()).isEqualTo(new StockMovementSearchCondition(
                    null, null, null, WarehouseType.HQ, Set.of(StockMovementResponseType.OUTBOUND),
                    Instant.parse("2026-11-14T15:00:00Z"), Instant.parse("2026-12-14T15:00:00Z")));
            assertThat(sort.getValue()).isEqualTo(new SortSpec<>(StockMovementSortField.CREATED_AT, Sort.Direction.DESC));
            // 두 이력 모두 서울 날짜 2026-12-13이므로 하루만 센다
            verify(stockMovementRepository).countByDays(condition.getValue(), null, List.of(day));

            assertThat(page.getContent()).extracting(StockMovementSummaryResponse::dayMovementCount)
                    .containsExactly(7L, 7L);
            assertThat(page.getContent()).extracting(StockMovementSummaryResponse::itemName)
                    .containsExactly("엔진오일", null);
            assertThat(page.getContent()).extracting(StockMovementSummaryResponse::movementType)
                    .containsExactly(StockMovementResponseType.OUTBOUND, StockMovementResponseType.FIELD_OUTBOUND);
            verifyNoInteractions(stockItemReader);
        }

        @Test
        @DisplayName("기록 일시가 아닌 정렬이면 날짜별 건수를 세지 않고 null이다")
        void skipsDayCountForOtherSort() {
            given(stockMovementRepository.search(any(), any(), any(), any()))
                    .willReturn(new PageImpl<>(List.of(first), PageRequest.of(0, 50), 1));

            PageResponse<StockMovementSummaryResponse> page = stockMovementService.getMovements(
                    search(null, null, null, null, null, "deltaQuantity,asc"), ADMIN);

            assertThat(page.getContent().get(0).dayMovementCount()).isNull();
            verify(stockMovementRepository, never()).countByDays(any(), any(), any());
        }

        @Test
        @DisplayName("검색어와 권한 범위, 기간을 저장소에 넘긴다")
        void passesKeywordScopeAndPeriod() {
            given(stockMovementRepository.search(any(), any(), any(), any()))
                    .willReturn(new PageImpl<>(List.of(), PageRequest.of(0, 50), 0));

            stockMovementService.getMovements(search("brk", null, 20L, LocalDate.of(2026, 12, 1),
                    LocalDate.of(2026, 12, 7), "createdAt,desc"), BRANCH_MANAGER);

            ArgumentCaptor<StockMovementSearchCondition> condition =
                    ArgumentCaptor.forClass(StockMovementSearchCondition.class);
            verify(stockMovementRepository).search(condition.capture(), eq("brk"), any(), any());
            assertThat(condition.getValue().scopeWarehouseId()).isEqualTo(20L);
            assertThat(condition.getValue().createdFrom()).isEqualTo(Instant.parse("2026-11-30T15:00:00Z"));
            assertThat(condition.getValue().createdTo()).isEqualTo(Instant.parse("2026-12-07T15:00:00Z"));
        }

    @ParameterizedTest(name = "{0} ~ {1}")
        @CsvSource({
                "2026-04-01, , STOCK_MOVEMENT_PERIOD_INCOMPLETE",
                ", 2026-04-30, STOCK_MOVEMENT_PERIOD_INCOMPLETE",
                "2026-04-30, 2026-04-01, STOCK_MOVEMENT_PERIOD_REVERSED",
                "2025-01-01, 2026-01-01, STOCK_MOVEMENT_PERIOD_TOO_LONG"
        })
        @DisplayName("기간은 함께 지정하고, 종료일이 시작일보다 앞서지 않으며, 최대 365일이다")
        void rejectsInvalidPeriod(LocalDate startDate, LocalDate endDate, StockErrorCode errorCode) {
            Throwable thrown = catchThrowable(() -> stockMovementService.getMovements(
                    search(null, null, null, startDate, endDate, null), ADMIN));

            assertErrorCode(thrown, errorCode);
            verifyNoInteractions(stockMovementRepository);
        }

        @Test
        @DisplayName("양 끝을 포함한 365일 기간은 허용한다")
        void allows365Days() {
            given(stockMovementRepository.search(any(), any(), any(), any()))
                    .willReturn(new PageImpl<>(List.of(), PageRequest.of(0, 50), 0));

            assertThatCode(() -> stockMovementService.getMovements(search(null, null, null,
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), null), ADMIN))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("지점 역할이 창고 유형을 지정하면 WAREHOUSE_TYPE_FILTER_NOT_ALLOWED다")
        void rejectsWarehouseTypeForBranch() {
            Throwable thrown = catchThrowable(() -> stockMovementService.getMovements(
                    search(null, WarehouseType.BRANCH, null, null, null, null), BRANCH_MANAGER));

            assertErrorCode(thrown, StockErrorCode.WAREHOUSE_TYPE_FILTER_NOT_ALLOWED);
            verifyNoInteractions(stockMovementRepository);
        }

        @Test
        @DisplayName("지점 역할이 소속 외 창고를 지정하면 WAREHOUSE_NOT_FOUND다")
        void rejectsForeignWarehouse() {
            Throwable thrown = catchThrowable(() -> stockMovementService.getMovements(
                    search(null, null, 1L, null, null, null), BRANCH_STAFF));

            assertErrorCode(thrown, WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
            verifyNoInteractions(stockMovementRepository);
        }
    }

    @Nested
    @DisplayName("재고 이력 상세 조회")
    class GetMovement {

        private static final UserResponse ACTOR = new UserResponse(1L, "정민수", "BR002");

        private final StockMovement fieldOut = withId(fieldOutbound(gangnamStock, -2, 38_500), 502L,
                Instant.parse("2026-12-07T01:42:00Z"));

        @Test
        @DisplayName("현장 출고는 단가와 수량 절댓값으로 금액을 계산하고 부품 정보를 붙인다")
        void returnsFieldOutboundWithAmount() {
            given(stockMovementRepository.findWithStockById(502L)).willReturn(Optional.of(fieldOut));
            given(stockItemReader.readItems(List.of(215L))).willReturn(Map.of(215L, item(215, "BRK-PAD", "브레이크 패드")));
            given(stockActorReader.readActor(1L)).willReturn(ACTOR);

            StockMovementResponse response = stockMovementService.getMovement(502L, BRANCH_MANAGER);

            assertThat(response.movementType()).isEqualTo(StockMovementResponseType.FIELD_OUTBOUND);
            assertThat(response.unit()).isEqualTo("SET");
            assertThat(response.unitPrice()).isEqualTo(38_500L);
            assertThat(response.totalAmount()).isEqualTo(77_000L);
            assertThat(response.referenceId()).isNull();
        }

        @Test
        @DisplayName("저장된 처리자 ID로 User에서 읽은 사번과 이름을 붙인다")
        void attachesActor() {
            given(stockMovementRepository.findWithStockById(502L)).willReturn(Optional.of(fieldOut));
            given(stockItemReader.readItems(List.of(215L))).willReturn(Map.of());
            given(stockActorReader.readActor(1L)).willReturn(ACTOR);

            StockMovementResponse response = stockMovementService.getMovement(502L, BRANCH_MANAGER);

            assertThat(response.actorEmployeeNumber()).isEqualTo("BR002");
            assertThat(response.actorName()).isEqualTo("정민수");
        }

        @Test
        @DisplayName("BRANCH_STAFF에게는 금액 필드를 비운다(null)")
        void hidesAmountForBranchStaff() {
            given(stockMovementRepository.findWithStockById(502L)).willReturn(Optional.of(fieldOut));
            given(stockItemReader.readItems(List.of(215L))).willReturn(Map.of());
            given(stockActorReader.readActor(1L)).willReturn(ACTOR);

            StockMovementResponse response = stockMovementService.getMovement(502L, BRANCH_STAFF);

            assertThat(response.unitPrice()).isNull();
            assertThat(response.totalAmount()).isNull();
            assertThat(response.itemName()).isNull();
        }

        @Test
        @DisplayName("단가가 없는 이력은 금액 조회 권한이 있어도 금액 필드를 비운다")
        void leavesAmountUnsetWhenPriceIsMissing() {
            StockMovement inbound = withId(movement(seoulStock, StockMovementType.INBOUND,
                    StockReferenceType.PURCHASE_ORDER, 200), 401L, Instant.parse("2026-04-19T05:30:02Z"));
            given(stockMovementRepository.findWithStockById(401L)).willReturn(Optional.of(inbound));
            given(stockItemReader.readItems(List.of(214L))).willReturn(Map.of());
            given(stockActorReader.readActor(1L)).willReturn(ACTOR);

            StockMovementResponse response = stockMovementService.getMovement(401L, ADMIN);

            assertThat(response.unitPrice()).isNull();
            assertThat(response.totalAmount()).isNull();
        }

        @Test
        @DisplayName("지점 역할이 소속 외 창고의 이력을 조회하면 STOCK_MOVEMENT_NOT_FOUND다")
        void rejectsForeignMovement() {
            StockMovement seoulMovement = withId(movement(seoulStock, StockMovementType.INBOUND,
                    StockReferenceType.PURCHASE_ORDER, 1), 401L, Instant.parse("2026-04-19T05:30:02Z"));
            given(stockMovementRepository.findWithStockById(401L)).willReturn(Optional.of(seoulMovement));

            Throwable thrown = catchThrowable(() -> stockMovementService.getMovement(401L, BRANCH_STAFF));

            assertErrorCode(thrown, StockErrorCode.STOCK_MOVEMENT_NOT_FOUND);
            verifyNoInteractions(stockItemReader, stockActorReader);
        }

        @Test
        @DisplayName("이력이 없으면 STOCK_MOVEMENT_NOT_FOUND다")
        void rejectsMissingMovement() {
            given(stockMovementRepository.findWithStockById(999L)).willReturn(Optional.empty());

            assertErrorCode(catchThrowable(() -> stockMovementService.getMovement(999L, ADMIN)),
                    StockErrorCode.STOCK_MOVEMENT_NOT_FOUND);
        }
    }
}
