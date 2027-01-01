package com.sasa.box.plugin.comic.venera

import android.util.Base64
import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

/**
 * Venera 官方 JS 运行时库（init.js）与 DockBox 桥接辅助函数。
 *
 * 来源：https://github.com/venera-app/venera 的 assets/init.js（GPL-3.0），
 * 仅将 setTimeout 改为同步实现以适配 DockBox 的同步桥接层；
 * dockbox.js 为 DockBox 自己补充的标准化辅助函数。
 * 源码保存在 src/main/venera/，此处为压缩后的内嵌副本。
 */
internal object VeneraJsInit {
    val script: String by lazy {
        val raw = Base64.decode(encoded, Base64.DEFAULT)
        GZIPInputStream(ByteArrayInputStream(raw)).use { input ->
            input.readBytes().toString(Charsets.UTF_8)
        }
    }

    private val encoded: String =
        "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" +
        "MXae/o/vPvvxv5VDXyn8djqbdoj5XlcUnPJKBgWDLqHskS+zugV2YG1JVm0XYLGFOwV4TR5fKFt5MFic1pOsV+ehNkqbRh9VXW+1" +
        "LToq7Ieak44R7nlWHxkirtSX3Fbiri3YhGyH+CK90aYX1UOXupTbwUPCunlnxRSo2YRsJFfTnuTpWkGHITGXnexL47tmLBTOtEoS" +
        "XxKzKgnH1he4DgohT/y00vuP7FeSzwZ3ws8FpdLwSqylU+KnjSOOtkTZ8UpSUvtiIdvXq5m+z/TCuAwFwBBtv57xzQxTgLb3d7Zv" +
        "7DwPlinGiHav76xmENveD+qlnQFCdfOzeD2K6w7KeWV/lzfxH/DmfJtjY7VtI1ZgpVM0jt+g9WFxM5wL37fP2BlA/Tm7rNbivF0W" +
        "r9geZ39r8pgvewObUz4YbvK7MCHnp8ZUqHRwrE98h9XmIVbfC5I0U27LYpcv39Qj9wAQIfIDqTh29lLchCMweTzM1WKoCmNJhVW8" +
        "FNdI57t8bohO45iN7VDWesMSjPtUrwLMWW7rg9z6U9xKW7Jco2KCs874RNlKPwotfA3bKTxU8FY73Lgv76W0GSk8JnraGFabqLgl" +
        "ks5nszjJwLatGlMLxuuZtjesHQvB3XTRboWc6blwThRzAUjZDi7LUdpmKb9oec0UaVxdiyKFxXX9krlmuUyY9FV3CWv922S2XULr" +
        "drmWvdA8bSA2LZvLBC8upGsW0edd/i6mr6bIwLGGynKLydJ+f34qxNNc+y2A8vGkmR0rDF+1/FKplfP2AIPmllyDFw46qzldmMm3" +
        "d8RETo2c1tjfi9VJ7iN+iYSifWMlTpyHA5WUr5Q8yYDFXn7qJbXuaCo1snhrzTJKgEbCg3xa7UJuv85W4bo7Xey2O120NKcNvWnl" +
        "qtwXNre/cI2rsa076td+sdo8RffYXHTpc+AEFWNFeAOYukVnV50CA8PnAzmZRwnkxVoDfpLE89kAStKP2jMxlV8+AD1d4CYspNhm" +
        "qvDhqF+wmBjbKg4X1ykV5iiuavRqIMDVgD37HNrZN3ZsDV4Vp9OrkqQgiuhZvXLwS91yS6x1qPKi5c6SIkYwYV2DxmujWJmCsECr" +
        "XuWKEs0ipMrvLyUjVQbmor6Kfu736n23avpzWFFF9YBfR2vhE1MS6AUHgfzaJ90wKRRkjckq4lLKETdkhGxEe3HJbVVNQ3esN4jr" +
        "jNvEmDU5RERPNJuIZpOCltbbyXiTtf3qsWhDTAANk0ZiHuUUhnQhdEMlYbzd0KwjycTidz7F/oh6+LPB8wgK3GvYIeGYkOZ93xzE" +
        "oikmUo+Q3qvWQUYPeWG54I2KgiN67riVsyyAbO8nC4XbbLhgM1gW1EG+V0k4WQs9VaS3eFclX5UQCRqOcqpbqQ9SMcsIqmdfsFC9" +
        "CckStq2gR2kPz2Ko+mIdLltRFMwjaijT3mQqOtiJGK2kMUguOWuQnFj5XXxE2+fRbPauSk1slJqZksZd5aQh2ilpiHZK6qOdkoZo" +
        "p2RF0U6WS3HSIrIpqXEorgqb4qE6UH8FYmoqGeQvZOcDwPgmIT7yreeiyXvpksy3+LAxVkzYGNeayipfuo2p15axbv4Ic211XcSC" +
        "oN9jZhj5U80NUHShEiY5nPxB5wXYFOGgI1xScIQr1bRd4fD9Z6IePwhdWndyRtVytWGxWrFUbTLEsGjKYb74VLo/27ggk+zerM4g" +
        "IwXLrl5trbF7swKKeVG6Mjmlk+yKc+w+Z/M5tvoQ2+ZlZ60q64arNW7yH6DW53LW8pmC5zCzeh43Zy4n7A3a6bgsSaAHLFO7tFnJ" +
        "QOsDbYqQobwCjTVbwm44U5tTfyfS1ztXoSqj6pSgiNdcYTWvwqm5S3ljPQVEpCxaqdSHKr7upeZBPj8pXqp66VJ32Yh6yFyToQhA" +
        "4dqy8jXA4i70om0nqqjeDIZZWl1zLl7TzCMUDaFUATGSq3ZU6aFIvLc37TnN+YXlSCW0B+Ip32p4D+y3fy2IaB8JXbM3KazETsSE" +
        "S6+RNiNMMZjrbepIpAq1KreH1WBjChdfL1KWQqU7vEFuwPeVFN7uyZ+IrKn/mnkXh6rX+83zG8fKWqwI+94zo1h3I9ea+QPQSxuU" +
        "t6y8QcEjVhIAjxLzG1ukwQ4A5DPTtcc1LZivSFB8qLrIDFyNJvM6l5NlZS1ngv0Wth1NJHprFRN6n5Ymdn4fcg66vZqFit1eoWqb" +
        "rktOaVFbwCg5mpdiVWnMGWbJ18ArZP/M3KoZ5TXrl/K7PWZoT4v2vz2y5Ze7Vjm45XPua5XjW3y0MPfU01L8GpplTlVPFWez/eQE" +
        "dqnh0Na+falyEuPHhQqTlNgioKW2NhNFu2Zec50qq7FV2/YE2pqumh1t6Ns0FZMzRlRzxixldC2Pu2olzmv5KrhS1+xFK+TatWtO" +
        "hf/6zz7+1Y8+/sXf/O57f/nJr/764//7/U/+8TeQBSmOHOaffvjDj3/6/u/+zV8++6dffvIX//OT7/2vp7/+W6uEg7def/DzZx/8" +
        "/bP/9MEnv3x/7WxDvShae1F3RYJzezYLj40WEFK7S0/qSFmplYV8dlkgCWIaKorcWYRC0YIxtTw4cC6IuqoLYme66LbXz/DFsWEJ" +
        "bu5gYLmDYIa4Qk48PdQT1wOW2sOGGJfa2iX5zuuom0sp4TjzH+ztpX7mOvY3X0dKCffltabWnMF0bRAGfIatITxKP5hChFkYU7Wg" +
        "JXYP5H1J9YEVE+/AeHC8kcZR2aloVDsnWFFxcnKwZgdezdee1Gi/xcUeSOTHBRinflcg3CsKopocRsoZvqavbp1nknX689n0U/j/" +
        "jQDq/Ff4AAA="
}
