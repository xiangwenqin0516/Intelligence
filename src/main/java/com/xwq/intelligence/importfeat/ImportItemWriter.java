package com.xwq.intelligence.importfeat;

import com.xwq.intelligence.importfeat.dto.ImportCommitRequest;
import com.xwq.intelligence.vault.VaultApp;
import com.xwq.intelligence.vault.VaultAppRepository;
import com.xwq.intelligence.vault.VaultItemService;
import com.xwq.intelligence.vault.VaultKeyContext;
import com.xwq.intelligence.vault.dto.VaultItemRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 粘贴导入的「逐条落库」单元（M1）。
 *
 * <h3>为什么每条一个独立事务</h3>
 * <p>导入是「逐条 try/catch 继续」的语义：某条失败只应跳过这一条。但 {@link VaultItemService#create}
 * 是带 {@code @Transactional} 的 Bean，经代理调用会加入外层事务；它抛出的
 * {@code BusinessException}（例如「有用户名但密码为空」）会把外层事务标记成
 * <b>rollback-only</b>，外层 catch 住也没用 —— 提交时 Spring 抛
 * {@code UnexpectedRollbackException} → 接口 500，整批回滚，与返回的 imported/skipped 统计矛盾。</p>
 *
 * <p>改成每条 {@code REQUIRES_NEW}：独立物理事务，失败只回滚这一条（连它新建的应用一起回滚，
 * 不会留下空应用），其余条目照常提交。</p>
 */
@Service
public class ImportItemWriter {

    private final VaultAppRepository appRepository;
    private final VaultItemService vaultItemService;

    public ImportItemWriter(VaultAppRepository appRepository, VaultItemService vaultItemService) {
        this.appRepository = appRepository;
        this.vaultItemService = vaultItemService;
    }

    /**
     * 在一个独立事务里完成「找到或新建应用 + 写入条目」。
     *
     * @param keyCtx 本次请求的保管箱密钥上下文：写入时要决定用服务端主密钥还是用户密钥
     * @return 写入结果（应用 id、是否本次新建的应用）
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Result createItem(Long userId, String appName, ImportCommitRequest.Item item, VaultKeyContext keyCtx) {
        VaultApp app = appRepository.findByUserIdAndName(userId, appName).orElse(null);
        boolean newApp = false;
        if (app == null) {
            app = appRepository.save(VaultApp.builder()
                .userId(userId)
                .name(appName)
                .itemCount(0)
                .build());
            newApp = true;
        }
        vaultItemService.create(userId, new VaultItemRequest(
            app.getId(),
            item.username() == null ? "" : item.username(),
            item.password() == null ? "" : item.password(),
            item.url(),
            item.notes(),
            null,
            null
        ), keyCtx);
        return new Result(app.getId(), newApp);
    }

    public record Result(Long appId, boolean newApp) {}
}
