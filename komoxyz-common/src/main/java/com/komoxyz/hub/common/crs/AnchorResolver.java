package com.komoxyz.hub.common.crs;

import com.komoxyz.hub.common.model.entity.Anchor;

/**
 * 按 id 查找 anchor 的回调。
 *
 * <p>为什么不让 common 直接查库：common 是纯 library，不能带 Mongo / JDBC 依赖；
 * 由 entity 模块实现这个接口注入即可。
 *
 * <p>返回 {@code null} 表示不存在；缺一半坐标的 anchor 由调用方跳过，不报错。
 */
@FunctionalInterface
public interface AnchorResolver {

    Anchor find(String anchorId);
}
