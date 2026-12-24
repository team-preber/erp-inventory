package com.preber.erpinventory.stock.application.item;

import com.preber.erpinventory.stock.api.dto.request.ItemSnapshotBatchRequest;
import com.preber.erpinventory.stock.api.dto.request.ItemSnapshotSyncRequest;
import com.preber.erpinventory.stock.domain.repository.ItemSnapshotRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ItemSnapshotService {

    private final ItemSnapshotRepository itemSnapshotRepository;
    private final Clock clock;

    @Transactional
    public long syncBatch(ItemSnapshotBatchRequest request) {
        Instant syncedAt = clock.instant();
        // 여러 배치가 겹칠 때 같은 순서로 DB 행을 잠가 교착을 피한다.
        List<ItemSnapshotSyncRequest> sorted = request.items().stream()
                .sorted(Comparator.comparing(ItemSnapshotSyncRequest::itemId))
                .toList();

        for (ItemSnapshotSyncRequest item : sorted) {
            itemSnapshotRepository.upsertUnlessOlder(item.itemId(), item.sku(), item.itemName(), item.categoryId(),
                    item.safetyQuantity(), item.active(), item.sourceVersion(), syncedAt);
        }
        return sorted.size();
    }
}
