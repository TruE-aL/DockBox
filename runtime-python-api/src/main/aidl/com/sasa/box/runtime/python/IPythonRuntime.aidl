package com.sasa.box.runtime.python;

/**
 * 跨进程 Python 运行时接口。
 * 所有复杂返回值统一编码为 JSON 字符串，避免 Parcelable 版本耦合。
 */
interface IPythonRuntime {
    String start(int port);
    boolean isReady();
    String loadSpider(String key, String cls, String ext);
    String invoke(String key, String method, String argsJson);
    String proxyInvoke(String paramsJson);
    String t4Api();
    String selfCheck();
    List<String> logs();
    String clear();
    String setConfig(String json);
    String setRecentPyKey(String key);
}
