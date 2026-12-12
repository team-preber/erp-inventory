package com.preber.erpinventory.warehouse.domain.repository;

import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branch;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.preber.erpcommon.querydsl.autoconfigure.ErpQuerydslAutoConfiguration;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpinventory.global.config.JpaAuditingConfig;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import jakarta.persistence.EntityManager;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.hibernate.Hibernate;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/**
 * 창고 조회 쿼리와 코드 시퀀스를 실제 PostgreSQL로 검증한다.
 * 창고명은 정렬 규칙(ICU, C)에 따라 순서가 달라지지 않도록 영문 대문자로 시작한다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnablePostgresTestContainer
@ImportAutoConfiguration(ErpQuerydslAutoConfiguration.class)
@Import(JpaAuditingConfig.class)
class WarehouseRepositoryTest {

    private static final PageRequest ALL = PageRequest.of(0, 50);
    private static final WarehouseSearchCondition NO_CONDITION = new WarehouseSearchCondition(null, null, null, null);
    private static final SortSpec<WarehouseSortField> CODE_ASC =
            new SortSpec<>(WarehouseSortField.CODE, Sort.Direction.ASC);

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private EntityManager entityManager;

    private Warehouse seoul;
    private Warehouse busan;

    @BeforeEach
    void setUp() {
        seoul = warehouseRepository.save(hq("WH-HQ-001", "S 서울 창고"));
        busan = warehouseRepository.save(hq("WH-HQ-002", "B 부산 창고"));
        Warehouse daejeon = warehouseRepository.save(hq("WH-HQ-003", "D 대전 창고"));

        warehouseRepository.save(branch("WH-BR-001", "G 강남지점", seoul));
        Warehouse seocho = warehouseRepository.save(branch("WH-BR-002", "S 서초지점_100%", seoul));
        warehouseRepository.save(branch("WH-BR-003", "H 해운대지점", busan));
        warehouseRepository.save(branch("WH-BR-004", "G 강남지점", busan));

        seocho.changeActive(false);
        daejeon.changeActive(false);

        entityManager.flush();
        entityManager.clear();
    }

    private Page<Warehouse> search(WarehouseSearchCondition condition) {
        return warehouseRepository.search(condition, CODE_ASC, ALL);
    }

    private static List<String> codes(Page<Warehouse> page) {
        return page.getContent().stream().map(Warehouse::getCode).toList();
    }

    @Test
    @DisplayName("조건이 없으면 HQ와 BRANCH를 한 목록에 코드 오름차순으로 반환하고 담당 공급 창고를 함께 가져온다")
    void returnsAllWarehousesWithSupplyWarehouseFetched() {
        Page<Warehouse> result = search(NO_CONDITION);

        assertThat(codes(result)).containsExactly(
                "WH-BR-001", "WH-BR-002", "WH-BR-003", "WH-BR-004", "WH-HQ-001", "WH-HQ-002", "WH-HQ-003");
        assertThat(result.getContent())
                .filteredOn(warehouse -> warehouse.getSupplyWarehouse() != null)
                .allSatisfy(warehouse -> assertThat(Hibernate.isInitialized(warehouse.getSupplyWarehouse())).isTrue());
    }

    @Test
    @DisplayName("검색어는 앞뒤 공백을 무시하고 창고명이나 코드에 대소문자 구분 없이 부분 일치한다")
    void searchesByKeyword() {
        assertThat(codes(search(new WarehouseSearchCondition("  강남 ", null, null, null))))
                .containsExactly("WH-BR-001", "WH-BR-004");
        assertThat(codes(search(new WarehouseSearchCondition("wh-hq", null, null, null))))
                .containsExactly("WH-HQ-001", "WH-HQ-002", "WH-HQ-003");
    }

    @Test
    @DisplayName("검색어의 %와 _는 글자 그대로 찾는다")
    void treatsLikeWildcardsLiterally() {
        assertThat(codes(search(new WarehouseSearchCondition("_100%", null, null, null))))
                .containsExactly("WH-BR-002");
        assertThat(codes(search(new WarehouseSearchCondition("%", null, null, null)))).containsExactly("WH-BR-002");
    }

    @Test
    @DisplayName("유형, 활성 여부, 담당 공급 창고 조건을 모두 만족하는 창고만 반환한다")
    void filtersByTypeActiveAndSupplyWarehouse() {
        assertThat(codes(search(new WarehouseSearchCondition(null, WarehouseType.HQ, true, null))))
                .containsExactly("WH-HQ-001", "WH-HQ-002");
        assertThat(codes(search(new WarehouseSearchCondition(null, null, false, null))))
                .containsExactly("WH-BR-002", "WH-HQ-003");
        assertThat(codes(search(new WarehouseSearchCondition(null, WarehouseType.BRANCH, null, seoul.getId()))))
                .containsExactly("WH-BR-001", "WH-BR-002");
    }

    @Test
    @DisplayName("페이지를 나누고 전체 건수를 센다")
    void paginates() {
        Page<Warehouse> result = warehouseRepository.search(NO_CONDITION, CODE_ASC, PageRequest.of(1, 3));

        assertThat(codes(result)).containsExactly("WH-BR-004", "WH-HQ-001", "WH-HQ-002");
        assertThat(result.getTotalElements()).isEqualTo(7);
        assertThat(result.hasNext()).isTrue();
    }

    static Stream<Arguments> sortFieldsAndDirections() {
        return Arrays.stream(WarehouseSortField.values())
                .flatMap(field -> Stream.of(Sort.Direction.ASC, Sort.Direction.DESC)
                        .map(direction -> Arguments.of(field, direction)));
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("sortFieldsAndDirections")
    @DisplayName("허용 정렬 필드와 방향대로 정렬하고 같은 값은 id 오름차순이다")
    void sortsByFieldThenId(WarehouseSortField field, Sort.Direction direction) {
        Page<Warehouse> result = warehouseRepository.search(NO_CONDITION, new SortSpec<>(field, direction), ALL);

        Comparator<Warehouse> key = switch (field) {
            case CODE -> Comparator.comparing(Warehouse::getCode);
            case NAME -> Comparator.comparing(Warehouse::getName);
            case ACTIVE -> Comparator.comparing(Warehouse::isActive);
        };
        if (direction.isDescending()) {
            key = key.reversed();
        }
        assertThat(result.getContent())
                .as("정렬 결과 창고 코드 %s", codes(result))
                .hasSize(7)
                .isSortedAccordingTo(key.thenComparing(Warehouse::getId));
    }

    @Test
    @DisplayName("유형별 잠금 조회는 비활성 창고까지 그 유형의 창고를 id 순서로 반환한다")
    void findsAllOfTypeInIdOrderForUpdate() {
        assertThat(warehouseRepository.findAllByTypeForUpdate(WarehouseType.HQ))
                .extracting(Warehouse::getCode)
                .containsExactly("WH-HQ-001", "WH-HQ-002", "WH-HQ-003");
    }

    @Test
    @DisplayName("창고 유형만 조회하고, 없는 창고는 빈 값이다")
    void findsTypeById() {
        assertThat(warehouseRepository.findTypeById(seoul.getId())).contains(WarehouseType.HQ);
        assertThat(warehouseRepository.findTypeById(-1L)).isEmpty();
    }

    @Test
    @DisplayName("권역 창고별 담당 지점 수는 비활성 지점도 센다")
    void countsBranchesIncludingInactive() {
        assertThat(warehouseRepository.countBySupplyWarehouse_Id(seoul.getId())).isEqualTo(2);
        assertThat(warehouseRepository.existsBySupplyWarehouse_IdAndActiveTrue(seoul.getId())).isTrue();
    }

    @Test
    @DisplayName("코드 시퀀스는 유형별로 따로 증가한다")
    void issuesSequencesPerType() {
        long hq = warehouseRepository.nextHqCodeSequence();
        long branch = warehouseRepository.nextBranchCodeSequence();

        assertThat(warehouseRepository.nextHqCodeSequence()).isEqualTo(hq + 1);
        assertThat(warehouseRepository.nextBranchCodeSequence()).isEqualTo(branch + 1);
    }

    @Test
    @DisplayName("같은 창고 코드는 UK_WAREHOUSES_CODE 제약으로 막는다")
    void rejectsDuplicateCode() {
        assertThatThrownBy(() -> warehouseRepository.saveAndFlush(hq("WH-HQ-001", "Z 중복 창고")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .cause()
                .isInstanceOfSatisfying(ConstraintViolationException.class, violation ->
                        assertThat(violation.getConstraintName()).isEqualToIgnoringCase("UK_WAREHOUSES_CODE"));
    }
}
