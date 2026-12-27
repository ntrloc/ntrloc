/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/* ntrloc javadoc theme: light/dark toggle and a package navigation pane built from javadoc's search indexes. */
(function () {
    'use strict';

    const THEME_KEY = 'ntrloc-docs.theme';
    const EXPANDED_KEY = 'ntrloc-docs.expanded';
    const SCROLL_KEY = 'ntrloc-docs.tree-scroll';

    function read(storage, key) {
        try { return storage.getItem(key); } catch (e) { return null; }
    }
    function write(storage, key, value) {
        try { storage.setItem(key, value); } catch (e) { /* storage unavailable */ }
    }

    // Theme: set before the body renders, so there is no flash of the wrong one.
    const darkQuery = window.matchMedia('(prefers-color-scheme: dark)');
    function chosenTheme() {
        const saved = read(localStorage, THEME_KEY);
        return saved === 'light' || saved === 'dark' ? saved : (darkQuery.matches ? 'dark' : 'light');
    }
    function applyTheme(theme) {
        document.documentElement.dataset.theme = theme;
        const button = document.querySelector('.nd-theme-toggle');
        if (button) {
            const next = theme === 'dark' ? 'light' : 'dark';
            button.setAttribute('aria-label', 'Switch to ' + next + ' theme');
            button.title = 'Switch to ' + next + ' theme';
            button.innerHTML = theme === 'dark' ? SUN : MOON;
        }
    }
    const SUN = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true">'
        + '<circle cx="12" cy="12" r="4.5"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/></svg>';
    const MOON = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round" aria-hidden="true">'
        + '<path d="M20.5 14.5A8.5 8.5 0 0 1 9.5 3.5a8.5 8.5 0 1 0 11 11z"/></svg>';
    const CHEVRON = '<svg viewBox="0 0 12 12" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4.5 2.5L8 6l-3.5 3.5"/></svg>';

    applyTheme(chosenTheme());
    darkQuery.addEventListener('change', () => {
        if (!read(localStorage, THEME_KEY)) applyTheme(chosenTheme());
    });

    function addThemeToggle() {
        const navContent = document.querySelector('.top-nav .nav-content');
        if (!navContent) return;
        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'nd-theme-toggle';
        button.addEventListener('click', () => {
            const next = document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark';
            write(localStorage, THEME_KEY, next);
            applyTheme(next);
        });
        const brand = document.createElement('a');
        brand.className = 'nd-brand';
        brand.href = root() + 'index.html';
        brand.textContent = 'ntrloc';
        navContent.insertBefore(brand, navContent.querySelector('ul.nav-list'));
        navContent.append(button);
        applyTheme(document.documentElement.dataset.theme);
    }

    // Package pane.
    const KINDS = {
        '8': ['annotation', '@', 'Annotation interface'],
        '9': ['enum', 'E', 'Enum class'],
        '10': ['interface', 'I', 'Interface'],
        '11': ['record', 'R', 'Record class'],
        '12': ['class', 'C', 'Class'],
        '13': ['exception', 'X', 'Exception class'],
    };

    function root() {
        return typeof pathtoroot === 'undefined' ? '' : pathtoroot; // javadoc's page-level const
    }
    function pathOf(href) {
        return new URL(href, location.href).pathname;
    }
    function whenIndexesLoaded(callback) {
        const started = Date.now();
        (function check() {
            if (typeof packageSearchIndex !== 'undefined' && typeof typeSearchIndex !== 'undefined') {
                callback(packageSearchIndex, typeSearchIndex);
            } else if (Date.now() - started < 10000) {
                setTimeout(check, 15);
            }
        })();
    }
    function commonPrefix(names) {
        if (names.length < 2) return '';
        let prefix = names[0].split('.');
        for (const name of names) {
            const parts = name.split('.');
            let i = 0;
            while (i < prefix.length && i < parts.length - 1 && prefix[i] === parts[i]) i++;
            prefix = prefix.slice(0, i);
        }
        return prefix.join('.');
    }
    function el(tag, className, text) {
        const node = document.createElement(tag);
        if (className) node.className = className;
        if (text !== undefined) node.textContent = text;
        return node;
    }
    function dotted(text) {
        // Lets long dotted names wrap after a dot.
        const fragment = document.createDocumentFragment();
        text.split('.').forEach((part, i, all) => {
            fragment.append(part + (i < all.length - 1 ? '.' : ''));
            if (i < all.length - 1) fragment.append(el('wbr'));
        });
        return fragment;
    }

    function buildPane(packages, types) {
        const grid = document.querySelector('.main-grid');
        if (!grid) return;

        const packageNames = packages.filter((p) => !p.u && p.k !== '18').map((p) => p.l).sort();
        const typesByPackage = new Map(packageNames.map((name) => [name, []]));
        for (const type of types) {
            if (typesByPackage.has(type.p)) typesByPackage.get(type.p).push(type);
        }
        const prefix = commonPrefix(packageNames);
        const expanded = new Set(JSON.parse(read(localStorage, EXPANDED_KEY) || '[]'));
        const here = location.pathname;

        const pane = el('nav', 'nd-packages');
        pane.setAttribute('aria-label', 'Packages');
        const header = el('div', 'nd-packages-header');
        const title = el('div', 'nd-packages-title', 'Packages');
        if (prefix) {
            title.append(' ');
            title.append(el('span', '', prefix));
        }
        const filter = el('input', 'nd-filter');
        filter.type = 'search';
        filter.placeholder = 'Filter packages and types';
        filter.setAttribute('aria-label', 'Filter packages and types');
        header.append(title, filter);

        const tree = el('ul', 'nd-tree');
        let current = null;

        for (const name of packageNames) {
            const packageDir = name.replace(/\./g, '/') + '/';
            const item = el('li', 'nd-package');
            item.dataset.name = name.toLowerCase();
            const row = el('div', 'nd-row');
            const twisty = el('button', 'nd-twisty');
            twisty.type = 'button';
            twisty.innerHTML = CHEVRON;
            twisty.setAttribute('aria-label', 'Toggle ' + name);
            const link = el('a');
            link.href = root() + packageDir + 'package-summary.html';
            link.title = name;
            link.append(dotted(prefix ? name.slice(prefix.length + 1) : name));
            row.append(twisty, link);

            const list = el('ul');
            const sorted = typesByPackage.get(name).sort((a, b) => a.l.localeCompare(b.l));
            for (const type of sorted) {
                const kind = KINDS[type.k || '12'] || KINDS['12'];
                const typeItem = el('li', 'nd-type');
                typeItem.dataset.name = type.l.toLowerCase();
                const typeRow = el('div', 'nd-row');
                const badge = el('span', 'nd-kind nd-kind-' + kind[0], kind[1]);
                badge.title = kind[2];
                const typeLink = el('a');
                typeLink.href = root() + (type.u || packageDir + type.l + '.html');
                const dot = type.l.lastIndexOf('.');
                if (dot > 0) typeLink.append(el('span', 'nd-nested', type.l.slice(0, dot + 1)));
                typeLink.append(type.l.slice(dot + 1));
                typeRow.append(badge, typeLink);
                typeItem.append(typeRow);
                list.append(typeItem);

                const typePath = pathOf(typeLink.href);
                const usePath = typePath.slice(0, typePath.lastIndexOf('/') + 1) + 'class-use/' + type.l + '.html';
                if (here === typePath || here === usePath) current = typeRow;
            }
            item.append(row, list);
            tree.append(item);

            const packagePath = pathOf(link.href);
            const packageBase = packagePath.slice(0, packagePath.lastIndexOf('/') + 1);
            const rest = here.startsWith(packageBase) ? here.slice(packageBase.length) : null;
            const inPackage = rest !== null && !rest.replace(/^class-use\//, '').includes('/');
            if (inPackage && !current) current = row;
            setExpanded(item, expanded.has(name) || inPackage);
            twisty.addEventListener('click', () => {
                const open = item.getAttribute('aria-expanded') !== 'true';
                setExpanded(item, open);
                if (open) expanded.add(name); else expanded.delete(name);
                write(localStorage, EXPANDED_KEY, JSON.stringify([...expanded]));
            });
        }
        if (current) {
            current.classList.add('nd-current');
            current.querySelector('a').setAttribute('aria-current', 'page');
        }

        filter.addEventListener('input', () => applyFilter(tree, filter.value.trim().toLowerCase()));

        pane.append(header, tree);
        grid.insertBefore(pane, grid.firstChild);

        const savedScroll = Number(read(sessionStorage, SCROLL_KEY));
        if (savedScroll) tree.scrollTop = savedScroll;
        if (current) {
            const paneBox = tree.getBoundingClientRect();
            const rowBox = current.getBoundingClientRect();
            if (rowBox.top < paneBox.top || rowBox.bottom > paneBox.bottom) {
                tree.scrollTop += rowBox.top - paneBox.top - paneBox.height / 3;
            }
        }
        window.addEventListener('pagehide', () => write(sessionStorage, SCROLL_KEY, String(tree.scrollTop)));
    }

    function setExpanded(item, open) {
        item.setAttribute('aria-expanded', open ? 'true' : 'false');
        item.querySelector('.nd-twisty').setAttribute('aria-expanded', open ? 'true' : 'false');
    }

    function applyFilter(tree, query) {
        let shown = 0;
        for (const item of tree.children) {
            if (!item.classList.contains('nd-package')) continue;
            if (!query) {
                item.classList.remove('nd-hidden');
                item.querySelectorAll('.nd-type').forEach((t) => t.classList.remove('nd-hidden'));
                item.querySelector('ul').style.removeProperty('display');
                shown++;
                continue;
            }
            const packageMatches = item.dataset.name.includes(query);
            let typeMatches = 0;
            item.querySelectorAll('.nd-type').forEach((t) => {
                const match = packageMatches || t.dataset.name.includes(query);
                t.classList.toggle('nd-hidden', !match);
                if (match && !packageMatches) typeMatches++;
            });
            const visible = packageMatches || typeMatches > 0;
            item.classList.toggle('nd-hidden', !visible);
            item.querySelector('ul').style.display = typeMatches > 0 ? 'block' : '';
            if (visible) shown++;
        }
        let empty = tree.querySelector('.nd-empty');
        if (!shown && !empty) {
            empty = el('li', 'nd-empty', 'Nothing matches.');
            tree.append(empty);
        } else if (shown && empty) {
            empty.remove();
        }
    }

    document.addEventListener('DOMContentLoaded', () => {
        addThemeToggle();
        whenIndexesLoaded(buildPane);
    });
})();
