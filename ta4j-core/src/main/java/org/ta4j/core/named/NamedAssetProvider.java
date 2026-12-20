/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.named;

/**
 * 用于贡献不可变命名资产简写绑定的服务提供商接口。
 * <p>
 * 在构建 {@link NamedAssetRegistry#defaultRegistry()} 时，通过
 * {@link java.util.ServiceLoader}
 * 可以发现实现方式。提供者应仅添加确定性的启动时间绑定，并且不得保留提供的构建器以备后续修改。
 *
 * @since 0.23.1
 */
public interface NamedAssetProvider {

    /**
     * 为提供的注册表构建器添加绑定。
     *
     * @param builder 正在构建的注册表构建器。
     * @since 0.23.1
     */
    void registerNamedAssets(NamedAssetRegistry.Builder builder);
}
