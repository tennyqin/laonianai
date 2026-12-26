(() => {
    'use strict';
    const forms = document.querySelectorAll('form.nationality-picker');
    if (!forms.length) return;

    const zh = document.documentElement.lang === 'zh';
    const tr = (en, cn) => zh ? cn : en;
    const aliases = {
        us: 'usa america united states of america',
        usa: 'usa america united states of america',
        gb: 'uk great britain britain england',
        uk: 'uk great britain britain england',
        korea: 'kr republic of korea',
        uae: 'ae emirates',
        germany: 'de deutschland',
        netherlands: 'nl holland',
        switzerland: 'ch',
        spain: 'es',
        italy: 'it',
        japan: 'jp',
        canada: 'ca',
        australia: 'au',
        france: 'fr',
        indonesia: 'id',
        singapore: 'sg',
        malaysia: 'my',
        thailand: 'th',
        russia: 'ru',
        philippines: 'ph',
        vietnam: 'vn',
        newzealand: 'nz',
        czechia: 'cz czech',
        turkey: 'tr turkiye'
    };

    function clean(value) {
        return String(value || '')
            .replace(/[’']/g, '')
            .normalize('NFD').replace(/[\u0300-\u036f]/g, '')
            .toLowerCase()
            .replace(/[^a-z0-9\u3400-\u9fff]+/g, ' ')
            .trim();
    }

    function makeInfo(option, index) {
        const name = option.textContent.trim();
        return {
            index,
            code: option.value,
            name,
            search: clean([name, option.dataset.search || '', option.value, aliases[option.value] || ''].join(' '))
        };
    }

    function matchesQuery(option, rawQuery) {
        const query = clean(rawQuery);
        if (!query) return true;
        if (/[\u3400-\u9fff]/.test(query)) return option.search.includes(query);
        const words = option.search.split(/\s+/);
        return query.split(/\s+/).every(part => words.some(word => word.startsWith(part)));
    }

    forms.forEach(form => {
        const select = form.querySelector('select[name="country"]');
        if (!select || select.dataset.enhanced === 'true') return;
        const label = form.querySelector('label[for="' + select.id + '"]');
        let optionIndex = 0;
        const optionGroups = [...select.querySelectorAll('optgroup')].map(group => ({
            label: group.label,
            options: [...group.querySelectorAll('option')].map(option => makeInfo(option, optionIndex++))
        })).filter(group => group.options.length);
        const otherOption = select.querySelector('option[value="other"]');
        const other = otherOption ? makeInfo(otherOption, optionIndex) : null;
        if (!optionGroups.length) return;

        const allCountries = optionGroups.flatMap(group => group.options);
        const knownOptions = other ? allCountries.concat(other) : allCountries;
        const originalPlaceholder = select.options[0] ? select.options[0].textContent.trim() : '';
        let committed = knownOptions.find(option => option.code === select.value) || null;
        let visible = [];
        let activeIndex = -1;
        let isOpen = false;

        const wrapper = document.createElement('div');
        wrapper.className = 'country-picker';

        const input = document.createElement('input');
        input.type = 'search';
        input.id = select.id + '-combobox';
        input.className = 'country-picker__input';
        input.placeholder = tr('Search country or code', '搜索国家或代码');
        input.autocomplete = 'off';
        input.spellcheck = false;
        input.setAttribute('role', 'combobox');
        input.setAttribute('aria-autocomplete', 'list');
        input.setAttribute('aria-haspopup', 'listbox');
        input.setAttribute('aria-required', 'true');
        input.setAttribute('aria-controls', select.id + '-listbox');
        input.setAttribute('aria-expanded', 'false');
        input.setAttribute('aria-label', label ? label.textContent.trim() : originalPlaceholder);
        if (committed) input.value = committed.name;

        const list = document.createElement('div');
        list.id = select.id + '-listbox';
        list.className = 'country-picker__list';
        list.setAttribute('role', 'listbox');
        list.setAttribute('aria-label', tr('Passport nationalities', '护照国籍'));
        list.hidden = true;

        const error = document.createElement('p');
        error.id = select.id + '-error';
        error.className = 'country-picker__error';
        error.setAttribute('role', 'alert');
        error.hidden = true;
        input.setAttribute('aria-describedby', error.id);

        const value = document.createElement('input');
        value.type = 'hidden';
        value.name = 'country';
        value.value = committed ? committed.code : '';

        wrapper.append(input, list, error, value);
        select.before(wrapper);
        const overlayRegion = wrapper.closest('.trip-start');
        select.hidden = true;
        select.disabled = true;
        select.dataset.enhanced = 'true';
        if (label) label.htmlFor = input.id;

        function syncValidity(message) {
            if (committed && input.value === committed.name) input.setCustomValidity('');
            else input.setCustomValidity(message || tr('Choose a nationality from the list.', '请从列表中选择国籍。'));
        }
        input.required = true;
        input.setCustomValidity(tr('Choose a nationality from the list.', '请从列表中选择国籍。'));

        function clearError() {
            error.hidden = true;
            error.textContent = '';
            input.removeAttribute('aria-invalid');
        }

        function showError(message) {
            error.textContent = message || input.validationMessage || tr('Choose a nationality from the list.', '请从列表中选择国籍。');
            error.hidden = false;
            input.setAttribute('aria-invalid', 'true');
        }

        function closeList() {
            if (!isOpen) return;
            isOpen = false;
            list.hidden = true;
            if (overlayRegion) overlayRegion.classList.remove('country-picker-open');
            input.setAttribute('aria-expanded', 'false');
            input.removeAttribute('aria-activedescendant');
        }

        function setActive(index) {
            if (!visible.length || index < 0) {
                activeIndex = -1;
                visible.forEach(item => item.element.classList.remove('is-active'));
                input.removeAttribute('aria-activedescendant');
                return;
            }
            activeIndex = (index + visible.length) % visible.length;
            visible.forEach((item, i) => item.element.classList.toggle('is-active', i === activeIndex));
            const active = visible[activeIndex].element;
            input.setAttribute('aria-activedescendant', active.id);
            if (isOpen) active.scrollIntoView({ block: 'nearest' });
        }

        function optionElement(option) {
            const row = document.createElement('div');
            row.id = select.id + '-option-' + option.index;
            row.className = 'country-picker__option';
            row.setAttribute('role', 'option');
            row.setAttribute('aria-selected', String(committed !== null && committed.code === option.code));
            row.textContent = option.name;
            row.addEventListener('mousedown', event => event.preventDefault());
            row.addEventListener('click', () => choose(option));
            return row;
        }

        function appendGroup(owner, labelText, options) {
            const group = document.createElement('div');
            group.setAttribute('role', 'group');
            const heading = document.createElement('div');
            heading.id = select.id + '-group-' + groupId++;
            heading.className = 'country-picker__group-label';
            heading.setAttribute('role', 'presentation');
            heading.textContent = labelText;
            group.setAttribute('aria-labelledby', heading.id);
            group.append(heading);
            for (const option of options) {
                const element = optionElement(option);
                group.append(element);
                visible.push({ element, option });
            }
            owner.append(group);
        }
        let groupId = 0;

        function renderList() {
            list.replaceChildren();
            list.scrollTop = 0;
            visible = [];
            const query = committed && input.value === committed.name ? '' : input.value;
            let countryMatches = 0;
            for (const group of optionGroups) {
                const matching = group.options.filter(option => matchesQuery(option, query));
                if (!matching.length) continue;
                countryMatches += matching.length;
                appendGroup(list, group.label, matching);
            }
            const otherMatches = other && matchesQuery(other, query);
            if (!countryMatches && !otherMatches) {
                const empty = document.createElement('div');
                empty.className = 'country-picker__empty';
                empty.setAttribute('role', 'presentation');
                empty.textContent = tr('No passports match “'+query.trim()+'”. Try a country name or code.', '没有匹配“'+query.trim()+'”的护照。请尝试国家名称或代码。');
                list.append(empty);
            }
            if (other && (otherMatches || countryMatches === 0)) appendGroup(list, tr('Other', '其他'), [other]);
            const wanted = committed ? visible.findIndex(item => item.option.code === committed.code) : -1;
            activeIndex = -1;
            setActive(wanted >= 0 ? wanted : (query ? 0 : -1));
        }

        function positionList() {
            if (!isOpen) return;
            const bounds = input.getBoundingClientRect();
            const viewport = window.visualViewport;
            const viewTop = viewport ? viewport.offsetTop : 0;
            const viewHeight = viewport ? viewport.height : window.innerHeight;
            const header = document.querySelector('.site-header');
            const headerBottom = Math.max(viewTop, header ? header.getBoundingClientRect().bottom : viewTop);
            const below = viewTop + viewHeight - bounds.bottom - 12;
            const above = bounds.top - headerBottom - 12;
            const openUp = below < 200 && above > below;
            const available = openUp ? above : below;
            list.classList.toggle('opens-up', openUp);
            list.style.maxHeight = Math.max(80, Math.min(360, available)) + 'px';
        }

        function openList() {
            if (isOpen) return;
            isOpen = true;
            list.hidden = false;
            if (overlayRegion) overlayRegion.classList.add('country-picker-open');
            input.setAttribute('aria-expanded', 'true');
            renderList();
            positionList();
        }

        function choose(option) {
            committed = option;
            input.value = option.name;
            value.value = option.code;
            select.value = option.code;
            input.setCustomValidity('');
            clearError();
            closeList();
            input.dispatchEvent(new Event('change', { bubbles: true }));
        }

        input.addEventListener('focus', () => {
            if (committed && input.value === committed.name) input.select();
            input.scrollIntoView({block: 'nearest', inline: 'nearest'});
            openList();
        });
        input.addEventListener('click', openList);
        input.addEventListener('input', () => {
            if (!committed || input.value !== committed.name) {
                committed = null;
                value.value = '';
                select.value = '';
            }
            syncValidity();
            openList();
            renderList();
            positionList();
        });
        input.addEventListener('invalid', event => {
            if (!committed) {
                const matches = knownOptions.filter(option => matchesQuery(option, input.value));
                if (input.value.trim() && matches.length === 1) {
                    choose(matches[0]);
                    event.preventDefault();
                    if (typeof form.requestSubmit === 'function') form.requestSubmit();
                    return;
                }
            }
            event.preventDefault();
            showError(input.validationMessage);
            openList();
            input.focus();
        });
        input.addEventListener('keydown', event => {
            if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
                event.preventDefault();
                openList();
                if (!visible.length) return;
                if (activeIndex < 0) setActive(event.key === 'ArrowDown' ? 0 : visible.length - 1);
                else setActive(activeIndex + (event.key === 'ArrowDown' ? 1 : -1));
            } else if (event.key === 'Home' && isOpen && visible.length) {
                event.preventDefault();
                setActive(0);
            } else if (event.key === 'End' && isOpen && visible.length) {
                event.preventDefault();
                setActive(visible.length - 1);
            } else if (event.key === 'Enter' && isOpen && activeIndex >= 0) {
                event.preventDefault();
                choose(visible[activeIndex].option);
            } else if (event.key === 'Escape' && isOpen) {
                event.preventDefault();
                closeList();
            } else if (event.key === 'Tab') {
                closeList();
            }
        });
        form.addEventListener('submit', event => {
            if (!committed || input.value !== committed.name) {
                event.preventDefault();
                showError();
                return;
            }
            value.value = committed.code;
            select.value = committed.code;
        });
        document.addEventListener('pointerdown', event => {
            if (!wrapper.contains(event.target)) closeList();
        });
        window.addEventListener('resize', positionList);
        window.addEventListener('scroll', positionList, {passive: true});
        if (window.visualViewport) window.visualViewport.addEventListener('resize', positionList);
    });
})();
