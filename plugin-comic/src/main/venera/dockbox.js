/*
 * DockBox extensions for the Venera JavaScript library.
 *
 * The base init.js is taken from Venera (https://github.com/venera-app/venera,
 * GPL-3.0) so that Venera ComicSource scripts can run unchanged.  The helpers
 * below only bridge DockBox's execution model (synchronous native bridge)
 * with Venera's asynchronous source API.
 */

function __dockboxNormalizeComic(c) {
    if (!c || typeof c !== 'object') return null;
    var coverUrl = c.cover == null ? '' : String(c.cover);
    var coverHeaders = null;
    try {
        var comic = globalThis.__source && globalThis.__source.comic;
        if (comic && typeof comic.onThumbnailLoad === 'function' && coverUrl.length > 0) {
            var cfg = comic.onThumbnailLoad(coverUrl);
            if (cfg && typeof cfg === 'object') {
                if (cfg.url) coverUrl = String(cfg.url);
                if (cfg.headers && typeof cfg.headers === 'object') coverHeaders = cfg.headers;
            }
        }
    } catch (e) {
        // Thumbnail config is optional; ignore source-side errors.
    }
    var tags = [];
    if (Array.isArray(c.tags)) {
        for (var i = 0; i < c.tags.length; i++) {
            var t = c.tags[i];
            if (t == null) continue;
            if (typeof t === 'object') {
                if (t.tag != null) tags.push(String(t.tag));
            } else {
                tags.push(String(t));
            }
        }
    }
    return {
        id: c.id == null ? '' : String(c.id),
        title: c.title == null ? '' : String(c.title),
        subtitle: c.subtitle != null ? String(c.subtitle)
            : (c.subTitle != null ? String(c.subTitle) : ''),
        cover: coverUrl,
        coverHeaders: coverHeaders,
        tags: tags,
        description: c.description == null ? '' : String(c.description),
        maxPage: c.maxPage == null ? null : c.maxPage,
        language: c.language == null ? null : String(c.language)
    };
}

function __dockboxNormalizeComics(list) {
    var out = [];
    if (!Array.isArray(list)) return out;
    for (var i = 0; i < list.length; i++) {
        var item = __dockboxNormalizeComic(list[i]);
        if (item) out.push(item);
    }
    return out;
}

function __dockboxMeta() {
    var s = globalThis.__source;
    var settings = [];
    if (s.settings && typeof s.settings === 'object') {
        var skeys = Object.keys(s.settings);
        for (var i = 0; i < skeys.length; i++) {
            var key = skeys[i];
            var v = s.settings[key] || {};
            var def = v.default;
            var defStr = '';
            var defType = typeof def;
            if (def != null && defType !== 'function') {
                if (defType === 'string') {
                    defStr = def;
                } else if (defType === 'boolean' || defType === 'number') {
                    defStr = String(def);
                } else {
                    try { defStr = JSON.stringify(def); } catch (e) { defStr = String(def); }
                }
            }
            var options = [];
            if (Array.isArray(v.options)) {
                for (var j = 0; j < v.options.length; j++) {
                    var o = v.options[j];
                    if (typeof o === 'string') {
                        options.push({ value: o, text: o });
                    } else if (o && typeof o === 'object') {
                        var ov = o.value == null ? '' : String(o.value);
                        var ot = o.text == null ? ov : String(o.text);
                        options.push({ value: ov, text: ot });
                    }
                }
            }
            settings.push({
                key: key,
                title: v.title == null ? key : String(v.title),
                type: v.type == null ? 'input' : String(v.type),
                defaultValue: defStr,
                defaultType: defType,
                options: options,
                description: v.description == null ? null : String(v.description),
                buttonText: v.buttonText == null ? null : String(v.buttonText)
            });
        }
    }
    var explore = [];
    if (Array.isArray(s.explore)) {
        for (var i = 0; i < s.explore.length; i++) {
            var p = s.explore[i] || {};
            explore.push({
                index: i,
                title: p.title == null ? '' : String(p.title),
                type: p.type == null ? '' : String(p.type)
            });
        }
    }
    var account = null;
    if (s.account && typeof s.account === 'object') {
        var a = s.account;
        var web = a.loginWithWebview;
        var ck = a.loginWithCookies;
        account = {
            hasPassword: typeof a.login === 'function',
            webLoginUrl: (web && web.url != null) ? String(web.url) : null,
            hasCheckStatus: !!(web && typeof web.checkStatus === 'function'),
            hasOnLoginSuccess: !!(web && typeof web.onLoginSuccess === 'function'),
            cookieFields: (ck && Array.isArray(ck.fields)) ? ck.fields.map(function (x) { return String(x); }) : null,
            hasCookieValidate: !!(ck && typeof ck.validate === 'function'),
            registerWebsite: (a.registerWebsite != null && String(a.registerWebsite).length > 0)
                ? String(a.registerWebsite) : null,
            hasLogout: typeof a.logout === 'function'
        };
    }
    var hasSearch = !!(s.search && (typeof s.search.load === 'function' || typeof s.search.loadNext === 'function'));
    return {
        name: s.name == null ? '' : String(s.name),
        key: s.key == null ? '' : String(s.key),
        version: s.version == null ? '1.0.0' : String(s.version),
        minAppVersion: s.minAppVersion == null ? null : String(s.minAppVersion),
        url: s.url == null ? '' : String(s.url),
        settings: settings,
        explore: explore,
        hasSearch: hasSearch,
        account: account,
        hasCategory: !!(s.category && s.category.title) || !!(s.categoryComics && typeof s.categoryComics.load === 'function'),
        hasFavorites: !!(s.favorites && typeof s.favorites === 'object'),
        hasComments: !!(s.comic && typeof s.comic.loadComments === 'function'),
        hasThumbnailLoader: !!(s.comic && typeof s.comic.loadThumbnails === 'function')
    };
}

async function __dockboxLoadExplore(index, page) {
    var pages = globalThis.__source.explore;
    if (!Array.isArray(pages) || !pages[index]) {
        throw 'Explore page not found: ' + index;
    }
    var p = pages[index];
    var type = p.type;
    var out = [];
    var maxPage = null;
    if (type === 'multiPageComicList') {
        var res;
        if (typeof p.load === 'function') {
            res = await p.load(page == null ? 1 : page);
        } else if (typeof p.loadNext === 'function') {
            res = await p.loadNext(String(page));
        } else {
            throw 'Explore page has no loader';
        }
        if (res) {
            out = __dockboxNormalizeComics(res.comics || []);
            if (res.maxPage != null) maxPage = res.maxPage;
            else if (res.next != null) maxPage = res.next;
        }
    } else if (type === 'mixed') {
        var res = await p.load(page == null ? 0 : page);
        var data = (res && Array.isArray(res.data)) ? res.data : [];
        for (var i = 0; i < data.length; i++) {
            var part = data[i];
            if (Array.isArray(part)) {
                var cs = __dockboxNormalizeComics(part);
                for (var j = 0; j < cs.length; j++) out.push(cs[j]);
            } else if (part && typeof part === 'object') {
                var cs = __dockboxNormalizeComics(part.comics || []);
                for (var j = 0; j < cs.length; j++) {
                    cs[j].category = part.title == null ? '' : String(part.title);
                    out.push(cs[j]);
                }
            }
        }
        if (res && res.maxPage != null) maxPage = res.maxPage;
    } else {
        var res = await p.load();
        if (Array.isArray(res)) {
            for (var i = 0; i < res.length; i++) {
                var part = res[i];
                if (!part) continue;
                var cs = __dockboxNormalizeComics(part.comics || []);
                for (var j = 0; j < cs.length; j++) {
                    cs[j].category = part.title == null ? '' : String(part.title);
                    out.push(cs[j]);
                }
            }
        } else if (res && typeof res === 'object') {
            var keys = Object.keys(res);
            for (var k = 0; k < keys.length; k++) {
                var cs = __dockboxNormalizeComics(res[keys[k]] || []);
                for (var j = 0; j < cs.length; j++) {
                    cs[j].category = keys[k];
                    out.push(cs[j]);
                }
            }
        }
    }
    return { comics: out, maxPage: maxPage };
}

function __dockboxSearchDefaultOptions() {
    var s = globalThis.__source.search;
    var options = [];
    if (!s || !Array.isArray(s.optionList)) return options;
    for (var i = 0; i < s.optionList.length; i++) {
        var item = s.optionList[i] || {};
        var list = Array.isArray(item.options) ? item.options : [];
        var def = item.default;
        if (def == null) {
            def = list.length > 0 ? String(list[0]).split('-')[0] : '';
        }
        options.push(String(def));
    }
    return options;
}

async function __dockboxSearch(keyword, page) {
    var s = globalThis.__source.search;
    if (!s) throw 'Search not supported';
    var options = __dockboxSearchDefaultOptions();
    var res;
    if (typeof s.load === 'function') {
        res = await s.load(keyword, options, page == null ? 1 : page);
    } else if (typeof s.loadNext === 'function') {
        res = await s.loadNext(keyword, options, String(page));
    } else {
        throw 'Search not supported';
    }
    if (!res) return { comics: [], maxPage: null };
    return {
        comics: __dockboxNormalizeComics(res.comics || []),
        maxPage: res.maxPage == null ? null : res.maxPage
    };
}

async function __dockboxLoadDetail(id) {
    var c = globalThis.__source.comic;
    if (!c || typeof c.loadInfo !== 'function') throw 'Comic details not supported';
    var r = await c.loadInfo(id);
    if (!r || typeof r !== 'object') throw 'Empty comic details';
    var chapters = [];
    var ch = r.chapters;
    if (ch && typeof ch === 'object') {
        if (Array.isArray(ch)) {
            for (var i = 0; i < ch.length; i++) {
                var e = ch[i];
                if (e && typeof e === 'object') {
                    chapters.push({
                        id: String(e.id != null ? e.id : i),
                        title: String(e.title != null ? e.title : (e.name != null ? e.name : '')),
                        group: e.group == null ? null : String(e.group)
                    });
                }
            }
        } else {
            var keys = Object.keys(ch);
            for (var i = 0; i < keys.length; i++) {
                var k = keys[i];
                var v = ch[k];
                if (v && typeof v === 'object' && !Array.isArray(v)) {
                    var gkeys = Object.keys(v);
                    for (var j = 0; j < gkeys.length; j++) {
                        var k2 = gkeys[j];
                        chapters.push({
                            id: String(k2),
                            title: v[k2] == null ? '' : String(v[k2]),
                            group: String(k)
                        });
                    }
                } else {
                    chapters.push({
                        id: String(k),
                        title: v == null ? '' : String(v),
                        group: null
                    });
                }
            }
        }
    }
    var tags = [];
    var tagMap = {};
    if (r.tags && typeof r.tags === 'object') {
        var tkeys = Object.keys(r.tags);
        for (var i = 0; i < tkeys.length; i++) {
            var ns = tkeys[i];
            var vals = r.tags[ns];
            if (!Array.isArray(vals)) continue;
            var clean = [];
            for (var j = 0; j < vals.length; j++) {
                if (vals[j] != null) clean.push(String(vals[j]));
            }
            tagMap[ns] = clean;
            for (var j = 0; j < clean.length; j++) tags.push(clean[j]);
        }
    }
    var coverUrl = r.cover == null ? '' : String(r.cover);
    var coverHeaders = null;
    try {
        if (typeof c.onThumbnailLoad === 'function' && coverUrl.length > 0) {
            var cfg = c.onThumbnailLoad(coverUrl);
            if (cfg && typeof cfg === 'object') {
                if (cfg.url) coverUrl = String(cfg.url);
                if (cfg.headers && typeof cfg.headers === 'object') coverHeaders = cfg.headers;
            }
        }
    } catch (e) {}
    return {
        title: r.title == null ? '' : String(r.title),
        subtitle: r.subtitle != null ? String(r.subtitle)
            : (r.subTitle != null ? String(r.subTitle) : ''),
        cover: coverUrl,
        coverHeaders: coverHeaders,
        description: r.description == null ? '' : String(r.description),
        tags: tags,
        tagMap: tagMap,
        chapters: chapters,
        isFavorite: r.isFavorite == null ? null : !!r.isFavorite,
        subId: r.subId == null ? null : String(r.subId),
        uploader: r.uploader == null ? null : String(r.uploader),
        updateTime: r.updateTime == null ? null : String(r.updateTime),
        uploadTime: r.uploadTime == null ? null : String(r.uploadTime),
        url: r.url == null ? null : String(r.url),
        stars: r.stars == null ? null : r.stars,
        maxPage: r.maxPage == null ? null : r.maxPage
    };
}

async function __dockboxLoadPages(comicId, epId) {
    var c = globalThis.__source.comic;
    if (!c || typeof c.loadEp !== 'function') throw 'Load pages not supported';
    var r = await c.loadEp(comicId, epId);
    var images = (r && Array.isArray(r.images)) ? r.images : [];
    var out = [];
    for (var i = 0; i < images.length; i++) {
        var img = images[i];
        if (img == null) {
            out.push({ key: '', url: '' });
        } else if (typeof img === 'string') {
            out.push({ key: img, url: img });
        } else if (typeof img === 'object') {
            var u = img.url != null ? String(img.url) : '';
            out.push({ key: u, url: u });
        } else {
            out.push({ key: String(img), url: String(img) });
        }
    }
    return out;
}

function __dockboxHasImageLoader() {
    return !!(globalThis.__source && globalThis.__source.comic &&
        typeof globalThis.__source.comic.onImageLoad === 'function');
}

async function __dockboxResolveImage(comicId, epId, imageKey) {
    var c = globalThis.__source.comic;
    if (!c || typeof c.onImageLoad !== 'function') {
        return { url: imageKey, headers: null, hasTransform: false };
    }
    var cfg = await c.onImageLoad(imageKey, comicId, epId);
    if (!cfg || typeof cfg !== 'object') {
        return { url: imageKey, headers: null, hasTransform: false };
    }
    var url = cfg.url != null ? String(cfg.url) : imageKey;
    var headers = (cfg.headers && typeof cfg.headers === 'object') ? cfg.headers : null;
    var hasTransform = false;
    if (typeof cfg.onResponse === 'function') {
        if (!globalThis.__dockboxTransforms) globalThis.__dockboxTransforms = {};
        globalThis.__dockboxTransforms[String(imageKey)] = cfg.onResponse;
        hasTransform = true;
    }
    var modifyImage = null;
    if (typeof cfg.modifyImage === 'string' && cfg.modifyImage.trim().length > 0) {
        modifyImage = cfg.modifyImage;
        hasTransform = true;
    }
    return {
        url: url,
        headers: headers,
        hasTransform: hasTransform,
        modifyImage: modifyImage
    };
}

async function __dockboxApplyTransform(imageKey, buffer) {
    var fn = globalThis.__dockboxTransforms
        ? globalThis.__dockboxTransforms[String(imageKey)]
        : null;
    if (typeof fn !== 'function') return buffer;
    var res = fn(buffer);
    if (res && typeof res.then === 'function') res = await res;
    if (res instanceof ArrayBuffer) return res;
    if (res && res.buffer instanceof ArrayBuffer) {
        return res.buffer.slice(res.byteOffset, res.byteOffset + res.byteLength);
    }
    return null;
}

async function __dockboxCallExplore(index, page) {
    return await __dockboxLoadExplore(index, page);
}

async function __dockboxCategoryLoad(category, param, optionsJson, page) {
    var cc = globalThis.__source.categoryComics;
    if (!cc || typeof cc.load !== 'function') throw 'Category not supported';
    var options = JSON.parse(optionsJson);
    var res = await cc.load(category, param, options, page == null ? 1 : page);
    if (!res) return { comics: [], maxPage: null };
    return {
        comics: __dockboxNormalizeComics(res.comics || []),
        maxPage: res.maxPage == null ? null : res.maxPage
    };
}
