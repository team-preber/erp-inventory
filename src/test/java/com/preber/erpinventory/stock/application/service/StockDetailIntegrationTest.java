package com.preber.erpinventory.stock.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.response.ItemStockResponse;
import com.preber.erpinventory.stock.api.dto.response.StockMovementResponse;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.application.user.StockActorReader;
import com.preber.erpinventory.stock.domain.fixture.StockFixture;
import com.preber.erpinventory.stock.domain.fixture.StockMovementFixture;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.stock.infra.client.user.dto.response.UserResponse;
import com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 부품별 재고 상세와 재고 이력 상세가 다른 서비스를 부르는 동안 DB 커넥션을 잡지 않는지 검증한다. */
@SpringBootTest
@EnablePostgresTestContainer
@EnableRedisTestContainer
class StockDetailIntegrationTest {

    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(1L, Role.ADMIN, null);
    private static final Long ITEM_ID = 990_214L;
    private static final ItemResponse ITEM =
            new ItemResponse(ITEM_ID, "SKU-DETAIL", "상세 부품", List.of("엔진"), null, "SET", 10, null, true);

    @Autowired
    private StockService stockService;

    @Autowired
    private StockMovementService stockMovementService;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private StockRepository stockRepository;

    @Autowired
    private StockMovementRepository stockMovementRepository;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private StockItemReader stockItemReader;

    @MockitoBean
    private StockActorReader stockActorReader;

    private final List<Boolean> connectionHeld = new ArrayList<>();
    private Warehouse warehouse;
    private Stock stock;
    private StockMovement movement;

    @BeforeEach
    void setUp() {
        given(stockItemReader.readItem(any())).willAnswer(invocation -> {
            recordConnection();
            return ITEM;
        });
        given(stockItemReader.readItems(any())).willAnswer(invocation -> {
            recordConnection();
            return Map.of(ITEM_ID, ITEM);
        });
        given(stockActorReader.readActor(any())).willAnswer(invocation -> {
            recordConnection();
            return new UserResponse(invocation.getArgument(0), "정민수", "BR002");
        });

        warehouse = warehouseRepository.save(
                WarehouseFixture.hq("WH-D-" + UUID.randomUUID().toString().substring(0, 8), "상세 창고"));
        stock = stockRepository.save(StockFixture.stock(warehouse, ITEM_ID, "SKU-DETAIL", 30));
        movement = stockMovementRepository.save(StockMovementFixture.fieldOutbound(stock, -2, 1_000));
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM stock_movements WHERE stock_id = ?", stock.getId());
        jdbcTemplate.update("DELETE FROM stocks WHERE id = ?", stock.getId());
        jdbcTemplate.update("DELETE FROM warehouses WHERE id = ?", warehouse.getId());
    }

    private void recordConnection() {
        connectionHeld.add(TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.hasResource(entityManagerFactory));
    }

    @Test
    @DisplayName("부품별 재고 상세는 DB 커넥션 없이 부품을 읽고 창고별 재고와 최근 이력을 채운다")
    void readsItemWithoutConnection() {
        ItemStockResponse detail = stockService.getItemStock(ITEM_ID, ADMIN);

        assertThat(connectionHeld).containsExactly(false);
        assertThat(detail.warehouses()).singleElement().extracting("warehouseName").isEqualTo("상세 창고");
        assertThat(detail.recentMovements()).singleElement().extracting("warehouseName").isEqualTo("상세 창고");
    }

    @Test
    @DisplayName("재고 이력 상세는 DB 커넥션을 돌려준 뒤 부품과 처리자를 읽는다")
    void releasesConnectionBeforeReadingItemAndActor() {
        StockMovementResponse detail = stockMovementService.getMovement(movement.getId(), ADMIN);

        assertThat(connectionHeld).containsExactly(false, false);
        assertThat(detail.itemSku()).isEqualTo("SKU-DETAIL");
        assertThat(detail.warehouseName()).isEqualTo("상세 창고");
        assertThat(detail.actorName()).isEqualTo("정민수");
    }
}
