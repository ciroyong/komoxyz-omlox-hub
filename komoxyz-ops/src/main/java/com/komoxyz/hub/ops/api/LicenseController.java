package com.komoxyz.hub.ops.api;

import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.model.ops.Lease;
import com.komoxyz.hub.common.model.ops.LicenseInfo;
import com.komoxyz.hub.common.model.ops.LicenseKey;
import com.komoxyz.hub.ops.service.LicenseService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 许可与租约（规范 License 组）。
 *
 * <p><b>{@code GET /license/lease} 是续期</b>：规范用 GET 表达"取一个新租约"，
 * 必须照做（客户端按此实现），不能因为不符合 REST 惯例改成本地读取。
 * 续期拿不到 Redis 锁时由 {@link LicenseService} 抛 409。
 *
 * <p>{@code /license/info} 与 {@code /license/starttrial} 的规范成功码是 <b>201</b>，
 * 不是 200 —— 标准客户端按 201 判定，改回 200 会让它认为调用失败。
 */
@RestController
@RequestMapping(ApiPaths.LICENSE)
public class LicenseController {

    private final LicenseService service;

    public LicenseController(LicenseService service) {
        this.service = service;
    }

    @GetMapping("/info")
    public ResponseEntity<LicenseInfo> info() {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.info());
    }

    @GetMapping("/starttrial")
    public ResponseEntity<Lease> startTrial() {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.startTrial());
    }

    @PutMapping("/key")
    public ResponseEntity<Void> updateKey(@Valid @RequestBody LicenseKey key) {
        service.updateKey(key.licenseKey());
        return ResponseEntity.noContent().build();
    }

    /** 续期语义；抢锁失败 → 409。 */
    @GetMapping("/lease")
    public Lease renew() {
        return service.renew();
    }

    @DeleteMapping("/lease")
    public ResponseEntity<Void> release() {
        service.release();
        return ResponseEntity.noContent().build();
    }
}
