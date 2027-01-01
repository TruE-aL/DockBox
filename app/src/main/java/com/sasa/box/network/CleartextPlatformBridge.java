package com.sasa.box.network;

import android.content.Context;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;

import javax.net.ServerSocketFactory;
import javax.net.SocketFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.X509TrustManager;

import okhttp3.Dns;
import okhttp3.Protocol;
import okhttp3.internal.ech.EchRetryPlan;
import okhttp3.internal.platform.ContextAwarePlatform;
import okhttp3.internal.platform.Platform;
import okhttp3.internal.tls.CertificateChainCleaner;
import okhttp3.internal.tls.TrustRootIndex;
import okio.ByteString;

/**
 * 把 OkHttp 的全局 Platform 包一层：仅对用户确认过的 HTTP 域名放行明文请求。
 *
 * 为什么需要它：Android 的 networkSecurityConfig 是静态 XML，无法在运行时按用户确认
 * 动态添加域名；OkHttp 的明文检查在 Platform.isCleartextTrafficPermitted(host) 执行。
 * 这里委托原来的 AndroidPlatform，只在白名单命中时返回 true，其余保持系统策略。
 * Java 实现是为了访问 OkHttp 的 internal Platform（Kotlin internal 仅编译期限制）。
 */
public final class CleartextPlatformBridge extends Platform implements ContextAwarePlatform {

    private final Platform delegate;

    private CleartextPlatformBridge(Platform delegate) {
        this.delegate = delegate;
    }

    /** 在 Application.onCreate 中尽早调用（OkHttp 客户端构造前）。 */
    public static void install() {
        try {
            Platform current = Platform.get();
            if (current instanceof CleartextPlatformBridge) return;
            Platform wrapper = new CleartextPlatformBridge(current);
            try {
                Field field = Platform.class.getDeclaredField("platform");
                field.setAccessible(true);
                field.set(null, wrapper);
            } catch (Throwable ignored) {
                // R8 可能重命名字段；退回 Kotlin companion 生成的访问器
                Platform.class
                        .getMethod("access$setPlatform$cp", Platform.class)
                        .invoke(null, wrapper);
            }
        } catch (Throwable ignored) {
            // 极端情况下不替换 Platform，保持系统默认策略（默认禁止明文）
        }
    }

    @Override
    public boolean isCleartextTrafficPermitted(String hostname) {
        if (CleartextAllowlist.INSTANCE.isAllowed(hostname)) return true;
        return delegate.isCleartextTrafficPermitted(hostname);
    }

    @Override
    public Context getApplicationContext() {
        if (delegate instanceof ContextAwarePlatform) {
            return ((ContextAwarePlatform) delegate).getApplicationContext();
        }
        return null;
    }

    @Override
    public void setApplicationContext(Context context) {
        if (delegate instanceof ContextAwarePlatform) {
            ((ContextAwarePlatform) delegate).setApplicationContext(context);
        }
    }

    @Override
    public SocketFactory getSocketFactory() {
        return delegate.getSocketFactory();
    }

    @Override
    public ServerSocketFactory getServerSocketFactory() {
        return delegate.getServerSocketFactory();
    }

    @Override
    public Dns getSystemDns() {
        return delegate.getSystemDns();
    }

    @Override
    public SSLContext newSSLContext() {
        return delegate.newSSLContext();
    }

    @Override
    public X509TrustManager platformTrustManager() {
        return delegate.platformTrustManager();
    }

    @Override
    public X509TrustManager trustManager(SSLSocketFactory sslSocketFactory) {
        return delegate.trustManager(sslSocketFactory);
    }

    @Override
    public void configureTlsExtensions(
            SSLSocket sslSocket,
            String hostname,
            List<Protocol> protocols,
            ByteString peerCertificates
    ) {
        delegate.configureTlsExtensions(sslSocket, hostname, protocols, peerCertificates);
    }

    @Override
    public EchRetryPlan echRetryPlan(SSLException e) {
        return delegate.echRetryPlan(e);
    }

    @Override
    public void afterHandshake(SSLSocket sslSocket) {
        delegate.afterHandshake(sslSocket);
    }

    @Override
    public String getSelectedProtocol(SSLSocket sslSocket) {
        return delegate.getSelectedProtocol(sslSocket);
    }

    @Override
    public List<String> getHandshakeServerNames(SSLSocket sslSocket) {
        return delegate.getHandshakeServerNames(sslSocket);
    }

    @Override
    public void connectSocket(Socket socket, InetSocketAddress address, int connectTimeout) throws IOException {
        delegate.connectSocket(socket, address, connectTimeout);
    }

    @Override
    public void log(String message, int level, Throwable t) {
        delegate.log(message, level, t);
    }

    @Override
    public Object getStackTraceForCloseable(String closer) {
        return delegate.getStackTraceForCloseable(closer);
    }

    @Override
    public void logCloseableLeak(String message, Object stackTrace) {
        delegate.logCloseableLeak(message, stackTrace);
    }

    @Override
    public CertificateChainCleaner buildCertificateChainCleaner(X509TrustManager trustManager) {
        return delegate.buildCertificateChainCleaner(trustManager);
    }

    @Override
    public TrustRootIndex buildTrustRootIndex(X509TrustManager trustManager) {
        return delegate.buildTrustRootIndex(trustManager);
    }

    @Override
    public SSLSocketFactory newSslSocketFactory(X509TrustManager trustManager) {
        return delegate.newSslSocketFactory(trustManager);
    }

    @Override
    public String toString() {
        return "CleartextPlatformBridge(" + delegate + ")";
    }
}
