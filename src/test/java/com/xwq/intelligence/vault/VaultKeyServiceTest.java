package com.xwq.intelligence.vault;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;

/**
 * {@link VaultKeyService} 单元测试（不依赖 Spring 上下文）。
 *
 * <p>覆盖：</p>
 * <ul>
 *   <li>启用自定义密钥后，条目被重新加密为用户密钥，且<b>服务端不保存密钥本身</b>；</li>
 *   <li>用错误密钥无法通过校验（keyCheck 解不开）；</li>
 *   <li>停用自定义密钥后，条目被重新加密回服务端主密钥；</li>
 *   <li>更换密钥必须提供正确的当前密钥，否则拒绝；</li>
 *   <li>「条目级是否加密用户名」在重加密过程中保持不变。</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class VaultKeyServiceTest {

    private static final Long USER_ID = 3L;
    private static final Long APP_ID = 1L;
    private static final String NEW_KEY = "correct-horse-battery";
    private static final String WRONG_KEY = "wrong-horse-battery";

    @Mock private VaultUserKeyRepository userKeyRepository;
    @Mock private VaultItemRepository itemRepository;

    private final Map<Long, VaultUserKey> userKeys = new HashMap<>();
    private final List<VaultItem> items = new ArrayList<>();

    private CryptoService cryptoService;
    private VaultKeyService keyService;

    @BeforeEach
    void setUp() {
        cryptoService = new CryptoService(
            Base64.getEncoder().encodeToString(new byte[32]), new String[]{"prod"});
        cryptoService.register();
        keyService = new VaultKeyService(userKeyRepository, itemRepository, cryptoService);
        // 测试里把 PBKDF2 迭代降到最低：算法本身已由生产配置保证强度，
        // 单测要的是逻辑正确而不是抗暴力破解
        ReflectionTestUtils.setField(keyService, "iterations", 1000);

        lenient().when(userKeyRepository.findByUserId(USER_ID)).thenAnswer(inv -> {
            VaultUserKey k = userKeys.get(USER_ID);
            return k == null ? Optional.empty() : Optional.of(k);
        });
        lenient().when(userKeyRepository.existsByUserId(USER_ID)).thenAnswer(inv -> userKeys.containsKey(USER_ID));
        lenient().when(userKeyRepository.save(any())).thenAnswer(inv -> {
            VaultUserKey k = inv.getArgument(0);
            userKeys.put(k.getUserId(), k);
            return k;
        });
        org.mockito.Mockito.doAnswer(inv -> {
            userKeys.remove(USER_ID);
            return null;
        }).when(userKeyRepository).deleteByUserId(USER_ID);
        lenient().when(itemRepository.findByUserIdOrderByCreatedAtDesc(USER_ID))
            .thenAnswer(inv -> new ArrayList<>(items));
        lenient().when(itemRepository.save(any())).thenAnswer(inv -> {
            VaultItem item = inv.getArgument(0);
            items.removeIf(r -> r.getId() != null && r.getId().equals(item.getId()));
            items.add(item);
            return item;
        });
    }

    @Test
    void enable_reencrypts_item_with_user_key_and_server_keeps_no_key() {
        items.add(masterItem("alice", "p@ssw0rd"));

        keyService.enable(USER_ID, NEW_KEY, null, true);

        // 条目已改用用户密钥加密：主密钥解不开
        assertEquals(VaultItem.KEY_TYPE_USER, items.get(0).getKeyType());
        assertNotEquals(cryptoService.doEncrypt("p@ssw0rd"), items.get(0).getPasswordCipher());

        // 服务端只保存盐 + 校验密文，绝不保存密钥本身
        VaultUserKey config = userKeys.get(USER_ID);
        assertFalse(config.getSalt().contains(NEW_KEY));
        assertFalse(config.getKeyCheck().contains(NEW_KEY));
        assertNotEquals(NEW_KEY, config.getSalt());
    }

    @Test
    void enable_encrypts_plain_usernames_by_default() {
        items.add(masterItem("alice", "p@ssw0rd"));

        keyService.enable(USER_ID, NEW_KEY, null, true);

        VaultItem after = items.get(0);
        assertTrue(after.getUsernameEncrypted());
        assertNull(after.getUsername());
        assertNotNull(after.getUsernameCipher());
    }

    @Test
    void enable_can_keep_usernames_plain_when_user_opts_out() {
        items.add(masterItem("alice", "p@ssw0rd"));

        keyService.enable(USER_ID, NEW_KEY, null, false);

        VaultItem after = items.get(0);
        assertFalse(after.getUsernameEncrypted());
        assertEquals("alice", after.getUsername());
    }

    @Test
    void correct_key_passes_verification_wrong_key_fails() {
        keyService.enable(USER_ID, NEW_KEY, null, true);

        assertTrue(keyService.verify(USER_ID, NEW_KEY));
        assertFalse(keyService.verify(USER_ID, WRONG_KEY));
        assertFalse(keyService.verify(USER_ID, null));
    }

    @Test
    void changing_key_requires_correct_current_key() {
        items.add(masterItem("alice", "p@ssw0rd"));
        keyService.enable(USER_ID, NEW_KEY, null, true);

        // 当前密钥不对 → 拒绝，且不改动数据
        BusinessException ex = assertThrows(BusinessException.class,
            () -> keyService.enable(USER_ID, "another-long-key", WRONG_KEY, true));
        assertEquals(ErrorCode.VAULT_KEY_INVALID, ex.getCode());
        assertEquals(VaultItem.KEY_TYPE_USER, items.get(0).getKeyType());

        // 当前密钥正确 → 允许更换
        keyService.enable(USER_ID, "another-long-key", NEW_KEY, true);
        assertTrue(keyService.verify(USER_ID, "another-long-key"));
        assertFalse(keyService.verify(USER_ID, NEW_KEY));
    }

    @Test
    void disable_reencrypts_item_back_to_master_key() {
        items.add(masterItem("alice", "p@ssw0rd"));
        keyService.enable(USER_ID, NEW_KEY, null, true);

        keyService.disable(USER_ID, NEW_KEY);

        assertEquals(VaultItem.KEY_TYPE_MASTER, items.get(0).getKeyType());
        // 主密钥能解开 → 确实改回服务端主密钥加密
        assertEquals("p@ssw0rd", cryptoService.doDecrypt(items.get(0).getPasswordCipher()));
        assertTrue(userKeys.isEmpty());
    }

    @Test
    void disable_with_wrong_key_is_rejected() {
        items.add(masterItem("alice", "p@ssw0rd"));
        keyService.enable(USER_ID, NEW_KEY, null, true);
        String cipherBefore = items.get(0).getPasswordCipher();

        BusinessException ex = assertThrows(BusinessException.class,
            () -> keyService.disable(USER_ID, WRONG_KEY));
        assertEquals(ErrorCode.VAULT_KEY_INVALID, ex.getCode());
        // 数据与配置都未被改动
        assertEquals(VaultItem.KEY_TYPE_USER, items.get(0).getKeyType());
        assertEquals(cipherBefore, items.get(0).getPasswordCipher());
        assertTrue(userKeys.containsKey(USER_ID));
    }

    @Test
    void username_encryption_flag_survives_reencryption() {
        VaultItem encrypted = masterItem("alice", "p@ssw0rd", 1L);
        encrypted.setUsernameEncrypted(true);
        encrypted.setUsername(null);
        encrypted.setUsernameCipher(cryptoService.doEncrypt("alice"));
        items.add(encrypted);

        VaultItem plain = masterItem("bob", "hunter2", 2L);
        items.add(plain);

        // encryptUsernames=false：各条目原有的加密状态保持不变
        keyService.enable(USER_ID, NEW_KEY, null, false);

        // 加密用户名的条目：仍标记为加密，明文列仍为空
        VaultItem after = items.get(0);
        assertTrue(after.getUsernameEncrypted());
        assertNull(after.getUsername());
        assertNotNull(after.getUsernameCipher());
        // 未加密用户名的条目：保持明文
        assertFalse(items.get(1).getUsernameEncrypted());
        assertEquals("bob", items.get(1).getUsername());
    }

    @Test
    void context_reflects_key_presence_and_correctness() {
        // 未启用 → 主密钥模式
        assertFalse(keyService.context(USER_ID, null).isCustomKeyEnabled());
        assertFalse(keyService.context(USER_ID, NEW_KEY).isCustomKeyEnabled());

        keyService.enable(USER_ID, NEW_KEY, null, true);

        VaultKeyContext ok = keyService.context(USER_ID, NEW_KEY);
        assertTrue(ok.isCustomKeyEnabled());
        assertTrue(ok.hasCustomKey());

        VaultKeyContext missing = keyService.context(USER_ID, null);
        assertTrue(missing.isCustomKeyEnabled());
        assertFalse(missing.hasCustomKey());

        VaultKeyContext wrong = keyService.context(USER_ID, WRONG_KEY);
        assertTrue(wrong.isCustomKeyEnabled());
        assertFalse(wrong.hasCustomKey());
        assertTrue(wrong.isKeyRejected());
    }

    @Test
    void status_reports_enabled_without_leaking_key_material() {
        VaultKeyStatusDTOAssert.notEnabled(keyService.status(USER_ID));

        keyService.enable(USER_ID, NEW_KEY, null, true);

        var status = keyService.status(USER_ID);
        assertTrue(status.enabled());
        assertNotEquals(NEW_KEY, String.valueOf(status));
    }

    @Test
    void status_reports_whether_provided_key_is_valid() {
        // 未启用 → keyValid 为 null（没有可比对的密钥）
        assertNull(keyService.status(USER_ID, NEW_KEY).keyValid());

        keyService.enable(USER_ID, NEW_KEY, null, true);

        assertTrue(keyService.status(USER_ID, NEW_KEY).keyValid());
        assertFalse(keyService.status(USER_ID, WRONG_KEY).keyValid());
        assertNull(keyService.status(USER_ID, null).keyValid());
    }

    /** 小工具：避免直接依赖 DTO 的具体实现做断言。 */
    static final class VaultKeyStatusDTOAssert {
        static void notEnabled(com.xwq.intelligence.vault.dto.VaultKeyStatus status) {
            assertFalse(status.enabled());
        }
    }

    private VaultItem masterItem(String username, String password) {
        return masterItem(username, password, null);
    }

    private VaultItem masterItem(String username, String password, Long id) {
        return VaultItem.builder()
            .id(id == null ? (long) (items.size() + 1) : id)
            .userId(USER_ID)
            .appId(APP_ID)
            .username(username)
            .usernameEncrypted(false)
            .passwordCipher(cryptoService.doEncrypt(password))
            .keyType(VaultItem.KEY_TYPE_MASTER)
            .build();
    }
}
