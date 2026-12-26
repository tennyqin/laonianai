(() => {
    const form = document.getElementById('country-guide-form');
    if (!form) return;

    const byId = (id) => document.getElementById(id);
    const get = (name) => form.elements.namedItem(name);
    const result = byId('guide-result');
    const submit = form.querySelector('button[type="submit"]');
    const submitLabel = submit.textContent;
    const history = byId('thai-history');
    const stays = byId('stay-list');
    const dateFormat = new Intl.DateTimeFormat(document.documentElement.lang, {
        dateStyle: 'long', calendar: 'gregory', timeZone: 'UTC'
    });
    let revision = 0;

    function showFieldset(id, visible) {
        const fieldset = byId(id);
        fieldset.hidden = !visible;
        fieldset.disabled = !visible;
        fieldset.querySelectorAll('[data-required]').forEach((field) => { field.required = visible; });
    }

    function addStay(focus) {
        stays.append(byId('stay-template').content.cloneNode(true));
        if (focus) stays.lastElementChild.querySelector('input').focus();
    }

    function syncForm() {
        const mode = get('mode').value;
        const ordinary = get('passport').value === 'ordinary';
        showFieldset('visit-fields', mode !== 'transit');
        showFieldset('transit-fields', mode === 'transit');
        byId('passport-confirm').hidden = !ordinary || mode === 'hainan';
        byId('baiyun-field').hidden = mode !== 'hainan';
        byId('hainan-confirm').hidden = mode !== 'hainan' || get('baiyunTransfer').value !== 'none';
        get('departureDate').min = get('entryDate').value;
        if (history) {
            const visible = mode === 'visit' && ordinary;
            showFieldset('thai-history', visible);
            const needsStays = visible && get('history').value === 'yes';
            byId('stay-fields').hidden = !needsStays;
            if (needsStays && !stays.children.length) addStay(false);
            stays.querySelectorAll('input').forEach((field) => { field.disabled = !needsStays; });
            stays.querySelectorAll('.remove-stay').forEach((button) => { button.disabled = stays.children.length < 2; });
        }
    }

    function requestBody() {
        const mode = get('mode').value;
        const input = {passport: get('passport').value, tripType: mode === 'transit' ? 'transit' : 'stay'};
        if (mode === 'transit') {
            Object.assign(input, {
                transitArrival: get('transitArrival').value.trim().replace(' ', 'T'),
            transitDeparture: get('transitDeparture').value.trim().replace(' ', 'T'),
                origin: get('origin').value, destination: get('destination').value, onward: get('onward').checked
            });
            return input;
        }
        Object.assign(input, {
            purpose: get('purpose').value, entryDate: get('entryDate').value, departureDate: get('departureDate').value,
            passportValid: get('passportValid').checked, checkHainan: mode === 'hainan', hainanOnly: get('hainanOnly').checked,
            baiyunTransfer: mode === 'hainan' ? get('baiyunTransfer').value : 'none'
        });
        if (history && !history.disabled) {
            const selection = get('history').value;
            input.historyConfirmed = selection === 'none' || selection === 'yes';
            input.stays = selection === 'yes' ? Array.from(stays.children, (row) => ({
                entryDate: row.querySelector('[data-stay="entryDate"]').value,
                departureDate: row.querySelector('[data-stay="departureDate"]').value
            })) : [];
        }
        return input;
    }

    function track(event, values) {
        if (typeof window.visaTrack === 'function') {
            window.visaTrack(event, {language: document.documentElement.lang, ...values});
        }
    }

    function showLink(id, url) {
        const link = byId(id);
        link.hidden = !url;
        if (url) link.href = url;
    }

    function showResult(data) {
        const heading = byId('result-heading');
        const status = heading.dataset[data.status] ? data.status : 'invalid';
        heading.textContent = heading.dataset[status];
        byId('result-message').textContent = data.message;
        const route = byId('result-route');
        const routeName = data.route ? route.dataset[data.route] : '';
        route.textContent = routeName || '';
        route.hidden = !routeName;
        result.dataset.status = status;
        byId('result-note').hidden = status === 'invalid';
        byId('result-dates').hidden = !data.latestDeparture;
        if (data.latestDeparture) {
            byId('result-start').textContent = dateFormat.format(new Date(data.countingStart));
            byId('result-deadline').textContent = dateFormat.format(new Date(data.latestDeparture));
        }
        if (history) {
            byId('result-estimate').hidden = data.estimatedDays === undefined;
            byId('estimate-days').textContent = data.estimatedDays ?? '';
        }
        showLink('result-source', data.officialSource);
        showLink('result-counting', data.countingSource);
        showLink('result-cumulative', data.cumulativeSource);
        ['prepare', 'visa', 'direct'].forEach((step) => { byId('next-' + step).hidden = data.nextStep !== step; });
        result.querySelector('.share-result')?.remove();
        if (status!=='invalid') window.ChinaShare?.result(result,'checker_result');
        result.hidden = false;
        result.focus();
    }

    byId('next-direct').addEventListener('click', () => {
        get('mode').value = 'visit';
        get('mode').dispatchEvent(new Event('input', {bubbles: true}));
        get('purpose').focus();
        track('country_guide_next_step', {route: 'direct'});
    });
    form.addEventListener('input', () => {
        revision++;
        result.hidden = true;
        syncForm();
    });
    if (history) {
        byId('add-stay').addEventListener('click', () => {
            revision++;
            result.hidden = true;
            addStay(true);
            syncForm();
        });
        stays.addEventListener('click', (event) => {
            const button = event.target.closest('.remove-stay');
            if (button && stays.children.length > 1) {
                revision++;
                result.hidden = true;
                button.closest('.stay').remove();
                syncForm();
                byId('add-stay').focus();
            }
        });
    }
    form.addEventListener('submit', async (event) => {
        event.preventDefault();
        const submitted = revision;
        result.hidden = true;
        submit.disabled = true;
        submit.textContent = form.dataset.loading;
        const route = get('mode').value;
        track('country_guide_check_start', {route});
        try {
            const response = await fetch(form.dataset.checkUrl, {
                method: 'POST',
                headers: {'Content-Type': 'application/json', 'Accept': 'application/json'},
                body: JSON.stringify(requestBody())
            });
            if (!response.ok) throw new Error('Guide request failed');
            const answer = await response.json();
            if (revision === submitted) {
                showResult(answer);
                track('country_guide_check_result', {route, result_status: answer.status, result_reason: answer.reason});
            }
        } catch {
            if (revision === submitted) showResult({status: 'invalid', message: form.dataset.retry});
        } finally {
            submit.disabled = false;
            submit.textContent = submitLabel;
        }
    });
    syncForm();
    form.hidden = false;
})();
