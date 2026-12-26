(function () {
    'use strict';
    var page = window.ChinaVisaPage || {}, zh = page.lang === 'zh';
    var byId = function (id) { return document.getElementById(id); };
    var tripForm = byId('trip-form');
    var deadlineForm = byId('deadline-form');
    var checkButton = byId('check-btn');
    if (!checkButton) return;

    var revision = { check: 0, deadline: 0 };
    var completed = { check: -1, deadline: -1 };
    var active = {};
    var started = false;
    var useDepartureDate = false;
    var checkHainan = page.selectedEntryMode === 'hainan';
    var checkLongTransit = page.selectedEntryMode === 'transit240';

    function tr(en, cn) { return zh ? cn : en; }
    function value(id) {
        var field = byId(id);
        var raw = field?.value || '';
        var time = byId(id + '-time');
        if (time) return raw && time.value ? raw + 'T' + time.value : '';
        return field?.getAttribute('type') === 'datetime-local' ? raw.trim().replace(' ', 'T') : raw;
    }
    function checked(id) { return byId(id)?.checked === true; }
    function tripType() { return tripForm?.querySelector('input[name="tripType"]:checked')?.value || ''; }
    function connectionLength() {
        return Date.parse(value('transitDeparture') + 'Z') - Date.parse(value('transitArrival') + 'Z');
    }
    function routeHint() {
        if (page.generalTransit) return 'transit24';
        if (tripType() === 'stay') return checkHainan ? 'hainan' : 'direct';
        if (tripType() === 'transit') {
            if (checkLongTransit || connectionLength() > 86400000) return 'transit240';
            return connectionLength() > 0 ? 'transit24' : 'auto';
        }
        return 'auto';
    }
    function track(name, extra) {
        try {
            if (typeof window.visaTrack === 'function') {
                window.visaTrack(name, Object.assign({ country_code: page.code, route: routeHint(), language: page.lang }, extra || {}));
            }
        } catch (ignored) { /* A tracking failure must not affect the checker. */ }
    }
    function setFields(id, visible) {
        var element = byId(id);
        if (!element) return;
        element.hidden = !visible;
        element.querySelectorAll('input, select, button').forEach(function (field) { field.disabled = !visible; });
    }
    function showFields() {
        if (!tripForm) return;
        var stay = tripType() === 'stay';
        var transit = tripType() === 'transit';
        setFields('hainan-choice', stay);
        if (byId('regional-entry')) byId('regional-entry').checked = checkHainan;
        setFields('visit-fields', stay);
        setFields('stay-days-field', stay && !useDepartureDate);
        setFields('departureDateField', stay && useDepartureDate);
        setFields('connection-fields', transit);
        setFields('port-fields', transit && page.longTransitListed && routeHint() === 'transit240');
        setFields('document-fields', stay || (transit && page.longTransitListed && routeHint() === 'transit240'));
        setFields('passport-confirmation', stay && value('passport') === 'ordinary' && !checkHainan);
        setFields('hainan-fields', stay && checkHainan);
        setFields('hainan-direct', stay && checkHainan && value('baiyunTransfer') === 'none');
        var shortTransit = transit && checkLongTransit && connectionLength() > 0 && connectionLength() <= 86400000;
        byId('return-to-short-transit').hidden = !shortTransit;
        byId('duration-toggle').textContent = useDepartureDate
            ? tr('Enter the number of days instead', '改填停留天数')
            : tr('Use a departure date instead', '改填离境日期');
        checkButton.hidden = !stay && !transit;
    }
    function inputData() {
        if (page.generalTransit) {
            return {
                entryMode: 'transit24', entryDate: value('entryDate'), days: value('days'),
                purpose: 'transit', origin: value('origin'), destination: value('destination'), onward: checked('onward')
            };
        }
        if (tripType() === 'transit') {
            return {
                entryMode: 'guided', tripType: 'transit', checkLongTransit: checkLongTransit, passport: value('passport'),
                entryPort: value('entryPort'), exitPort: value('exitPort'), visitArea: value('visitArea'),
                transitArrival: value('transitArrival'), transitDeparture: value('transitDeparture'),
                origin: value('origin'), destination: value('destination'), onward: checked('onward')
            };
        }
        return {
            entryMode: 'guided', tripType: 'stay', checkHainan: checkHainan, hainanOnly: checked('hainanOnly'),
            baiyunTransfer: checkHainan ? value('baiyunTransfer') : 'none',
            passport: value('passport'), passportValid: checked('passportValid'), purpose: value('purpose'),
            entryDate: value('entryDate'), days: useDepartureDate ? '' : value('days'),
            departureDate: useDepartureDate ? value('departureDate') : ''
        };
    }
    function collapseCheck(closed) {
        if (!tripForm) return;
        tripForm.hidden=closed;
        byId('edit-check').hidden=!closed;
    }
    function invalidate(tool) {
        if (tool==='check') collapseCheck(false);
        revision[tool]++;
        if (active[tool]) active[tool].abort();
        byId(tool === 'deadline' ? 'calculator-result' : 'check-result').style.display = 'none';
    }
    function addAction(parent, label, run) {
        var button = addText(parent, 'button', label);
        button.type = 'button';
        button.className = 'checker-link';
        button.addEventListener('click', run);
    }
    function addText(parent, tag, text) { var el = document.createElement(tag); el.textContent = text; parent.appendChild(el); return el; }
    function addLink(parent, url, label, action) {
        if (!url || (!url.startsWith('/') && !url.startsWith('#') && !url.startsWith('https://'))) return;
        var a = document.createElement('a'); a.href = url; a.textContent = label; a.dataset.action = action; parent.appendChild(a);
    }
    function render(reply, target, route, data) {
        var titles = {
            eligible: tr('The trip matches the basic unilateral visa-free conditions', '所填行程符合单方面免签基础条件'),
            calculated: tr('Departure date under the unilateral 30-day rule', '按单方面30天规则计算的离境日期'),
            ineligible: tr('This trip does not meet this route’s requirements', '本行程不符合这条路径的条件'),
            invalid: tr('Check your trip details', '请检查行程信息'),
            pending: tr('More checks are needed before you book', '预订前还需核对以下条件')
        };
        var routeLabels = {
            direct: tr('Direct-entry screening', '直接入境筛查'),
            transit24: tr('24-hour transit', '24小时过境'),
            transit240: tr('240-hour transit', '240小时过境'),
            hainan: tr('Hainan regional visa-free entry', '海南区域免签')
        };
        target.replaceChildren(); target.className = 'result ' + (reply.status === 'eligible' ? 'ok' : reply.status === 'ineligible' || reply.status === 'invalid' ? 'bad' : 'warn');
        target.style.display = 'block';
        target.tabIndex = -1;
        addText(target, 'h3', titles[reply.status]);
        if (reply.reason === 'transit24_port_check') {
            addText(target, 'p', tr('Your connection meets the time and onward-route checks. Check these details before you travel.', '中转时间和第三地条件符合基础要求。出发前请继续确认以下事项。'));
        } else {
            addText(target, 'p', zh ? reply.messageZh : reply.messageEn);
        }
        if (reply.recommendedRoute && routeLabels[route] && reply.status !== 'eligible') addText(target, 'p', tr('Route checked: ', '本次核对路径：') + routeLabels[route]);
        if (reply.indicativeLatestDeparture && !Object.values(reply.portReference || {}).includes('unknown')) addText(target,'p',tr('Indicative final day, subject to admission: ', '基础条件满足并获准入境时的参考最后停留日：') + reply.indicativeLatestDeparture + tr(' (China time)', '（中国时间）'));
        var reference = reply.portReference;
        if (reference) {
            for (var field of ['entry','exit']) {
                if (!reference[field]) continue;
                var label = field === 'entry' ? tr('Entry port · ', '入境口岸 · ') : tr('Exit port · ', '出境口岸 · ');
                var match = reference[field] === 'listed' ? tr('On the 240-hour list.', '在240小时过境名单内。')
                    : reference[field] === 'guangdong' ? tr('Guangdong allows departure through any open port. Confirm it handles your international departure.', '广东允许从所有对外开放口岸出境，请确认该口岸可办理本次出境。')
                    : tr('No match. Confirm with border inspection or choose a designated port before booking.', '未匹配，请在预订前向边检确认或改选指定口岸。');
                addText(target, reference[field] === 'unknown' ? 'strong' : 'p', label + match);
            }
            if (reference.areaEn) addText(target,'p',tr('Permitted travel area · ', '允许活动范围 · ') + (zh ? reference.areaZh : reference.areaEn));
            if (reference.area === 'unknown') addText(target,'strong',tr('Region not listed. Do not assume you may travel there.', '未匹配该地区，不能默认获准前往。'));
        }
        var checks = {
            entry_exit_ports: tr('Check the designated entry and exit ports. In Guangdong, departure is allowed through any open port.', '核对适用入出境口岸。广东省可从全省所有对外开放口岸出境。'),
            open_transit_ports: tr('Confirm that your ports are open to foreign travelers.', '核对行程口岸是否对外开放。'),
            permitted_areas: tr('Check each city you plan to visit against the permitted areas.', '逐一核对计划到访的城市是否位于允许区域。'),
            travel_documents: tr('Verify your travel document and its required validity.', '核对旅行证件类型及所需有效期。'),
            admitted_timing: tr('The 240-hour period starts at 00:00 the day after entry. Follow the actual deadline granted by border inspection.', '240小时自入境次日零时起算，实际离境截止时间以边检准许为准。'),
            transit_activities: tr('Tourism, business, visits and family visits may be permitted in the approved area. Work, study and news reporting require the appropriate visa.', '在获准区域内可从事旅游、商务、访问、探亲等活动。工作、学习、新闻采访报道应事先办妥相应签证。'),
            temporary_entry_permission: tr('Stay inside the port’s restricted area unless border inspection grants a temporary entry permit.', '请留在口岸限定区域内。确需离开时，须先取得边检签发的临时入境许可。'),
            baiyun_times: tr('Verify the flight times for each connection. The checker cannot determine the transfer duration from dates alone.', '请按实际航班时间核实每次中转时长，仅凭日期无法判断。'),
            hainan_ports: tr('Confirm arrival and departure through open Hainan ports.', '确认通过海南对外开放口岸入出境。'),
            hainan_only: tr('Keep all activities within Hainan Province.', '所有活动须限于海南省内。'),
            agreement_conditions: tr('Check the purposes and stay calculation in the applicable agreement.', '请核对该协定覆盖的事由及停留计时规则。'),
            previous_stays: tr('Check previous stays and any cumulative limit under your agreement.', '按具体协定核对既往停留及累计上限。')
        };
        if (Array.isArray(reply.missingChecks)) {
            var list = document.createElement('ul');
            target.appendChild(list);
            reply.missingChecks.forEach(function (key) {
                if (key === 'entry_exit_ports' && reference?.entry === 'listed' && reference.exit === 'listed') return;
                if (key === 'previous_stays' && reply.cumulativeSource) return;
                if (checks[key]) addText(list, 'li', checks[key]);
            });
        }
        if (reply.canCheckHainan) {
            addAction(target, tr('Check Hainan regional entry', '核对海南区域免签'), function () {
                checkHainan = true;
                byId('hainanOnly').checked = false;
                invalidate('check');
                showFields();
                byId('baiyunTransfer').focus();
            });
        }
        if (reply.canCheckLongTransit) {
            addAction(target, tr('Also check the 240-hour policy', '同时核对240小时过境政策'), function () {
                checkLongTransit = true;
                invalidate('check');
                showFields();
                byId('passport').focus();
            });
        }
        if (reply.countingStart) addText(target, 'p', tr('Day 1: ', '第1天：') + reply.countingStart);
        if (reply.plannedDeparture) addText(target, 'p', tr('Planned departure: ', '计划离境日期：') + reply.plannedDeparture);
        if (reply.latestDeparture) {
            addText(target, 'p', tr('Last day if granted the full 30-day stay: ', '如获准停留满30天，最后一日为：') + reply.latestDeparture + tr(' (China time)', '（中国时间）'));
            addText(target, 'p', zh ? reply.departureNoteZh : reply.departureNoteEn);
        }
        if (reply.perEntryDays) addText(target, 'p', tr('Listed per-entry days: ', '记录的单次天数：') + reply.perEntryDays);
        if (reply.minimumPassportMonths) {
            addText(target, 'p', tr('Minimum remaining passport validity: ', '护照所需剩余有效期至少为：')
                + reply.minimumPassportMonths + tr(' months.', '个月。'));
        }
        if (reply.cumulativeDays && reply.cumulativeWindowDays) {
            addText(target, 'p', zh
                ? '从免签停留的任意一日向前核对' + reply.cumulativeWindowDays + '日，累计免签停留不得超过' + reply.cumulativeDays + '日。持签证、居留证件等签证证件或APEC商旅卡停留的时间不计入。请核对历史记录和本次剩余额度。'
                : 'For any day of your visa-free stay, look back ' + reply.cumulativeWindowDays + ' days. Visa-free stays must total no more than ' + reply.cumulativeDays + ' days. Time covered by a visa, residence document or APEC Business Travel Card is excluded. Check your stay history and remaining allowance.');
        }
        if (reply.verifiedAsOf && !page.generalTransit) addText(target, 'small', tr('Rules last checked · ', '规则最近核对 · ') + reply.verifiedAsOf);
        var links = document.createElement('div'); links.className = 'links'; target.appendChild(links);
        if (reply.cumulativeDays && byId('stay-plan-form')) addLink(links,'#stay-calculator',tr('Calculate remaining days','计算剩余停留天数'),'article_calculator_jump');
        if (reply.officialSource && !page.generalTransit) addLink(links, reply.officialSource, tr('Verify the official source', '核对官方来源'), 'official_source_click');
        if (reply.countingSource) addLink(links, reply.countingSource, route === 'hainan' ? tr('NIA stay calculation', '移民局停留计时规定') : tr('Official transit timing explanation', '官方过境计时说明（英文）'), 'official_source_click');
        if (reply.cumulativeSource) addLink(links, reply.cumulativeSource, tr('Official cumulative-stay explanation (Chinese)', '官方累计停留计时说明'), 'official_source_click');
        var policy = route === 'transit240' && page.longTransitListed ? 'transit' : route === 'hainan' && reply.officialSource ? 'hainan' : null;
        addLink(links, page.generalTransit ? '/visa-guide?lang=' + page.lang : '/country/' + encodeURIComponent(page.code) + (policy ? '/' + policy : '') + '?lang=' + page.lang, page.generalTransit ? tr('Visa options if this connection does not fit', '不符合时查看签证路径') : tr('Review country rules', '查看国家规则'), 'next_step_click');
        if(['pending', 'ineligible'].includes(reply.status) && !page.generalTransit)addLink(links,'/visa-guide?lang='+page.lang,tr('Check visa options','查看签证路径'),'next_step_click');
        if(route === 'transit24' && !page.generalTransit && (reply.status !== 'pending' || !window.ChinaPlan))addLink(links,'/articles/leave-airport-china-24-hour-transit?lang='+page.lang,tr('Can I leave the airport?','可以离开机场吗？'),'next_step_click');
        if (policy === 'transit') {
            addLink(links, '/transit-ports?lang=' + page.lang, tr('Look up ports and permitted areas', '查询适用口岸和活动区域'), 'next_step_click');
            addLink(links, '/articles/multi-city-travel-240-hour-china-transit?lang=' + page.lang, tr('Check travel between cities', '核对多城市活动范围'), 'next_step_click');
        }
        if (reply.status === 'calculated') addLink(links, '#eligibility-checker', tr('Check your trip against the policy', '继续核对行程资格'), 'next_step_click');
        if (reply.status === 'eligible') {
            addLink(links, '/articles/return-onward-ticket-china-visafree?lang=' + page.lang, tr('Ticket preparation', '客票准备'), 'next_step_click');
            addLink(links, '/articles/24h-accommodation-registration-china?lang=' + page.lang, tr('Accommodation registration', '住宿登记'), 'next_step_click');
        }
        if (data) {
            if (target.id==='check-result' && reply.status==='eligible') collapseCheck(true);
            if (reply.status!=='invalid') window.ChinaShare?.result(target,target.id==='check-result'?'checker_result':'date_result');
            const values = {...data, departureDate:data.departureDate || reply.plannedDeparture};
            links.querySelectorAll('a[href="#stay-calculator"],a[href="#eligibility-checker"]').forEach(a=>window.ChinaTrip?.forward(a,values));
            const currentCity = data.visitArea || (data.tripType !== 'transit' ? city : '');
            if (reply.status !== 'pending' || ['port_area_unverified','transit24_port_check','hainan_conditions','agreement_verification'].includes(reply.reason)) {
                window.ChinaTrip?.next(target,{code:page.code,route,city:currentCity,data:values,status:reply.status});
            }
        }
        target.focus({preventScroll:true});
        const scrollTarget = target.id==='check-result' && tripForm?.hidden ? byId('edit-check') : target;
        scrollTarget.scrollIntoView({block:'start'});
    }

    async function submit(tool) {
        if (active[tool]) return;
        var calculate = tool === 'deadline';
        if (page.generalTransit) {
            if (!['nationality', 'entryDate', 'days', 'origin', 'destination'].every(function (id) {
                return byId(id).reportValidity();
            })) return;
            page.code = value('nationality');
        }

        var data = calculate ? { entryDate: value('deadline-entry-date') } : inputData();
        var button = calculate ? byId('calculate-btn') : checkButton;
        var target = byId(calculate ? 'calculator-result' : 'check-result');
        var current = revision[tool];
        var route = calculate ? 'direct' : routeHint();
        var controller = new AbortController();
        var timeout = window.setTimeout(function () { controller.abort(); }, 20000);
        active[tool] = controller;
        button.disabled = true;
        target.style.display = 'block';
        target.className = 'result';
        target.textContent = calculate ? tr('Calculating…', '正在计算…') : tr('Checking…', '正在核验…');
        if (calculate) track('date_calculation_start', { route: route });
        try {
            var endpoint = '/api/eligibility/' + encodeURIComponent(page.code) + (calculate ? '/deadline' : '');
            var response = await fetch(endpoint, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                cache: 'no-store',
                signal: controller.signal,
                body: JSON.stringify(data)
            });
            if (!response.ok) throw new Error('request_failed');
            var reply = await response.json();
            if (!reply || !['eligible', 'pending', 'ineligible', 'invalid', 'calculated'].includes(reply.status)) {
                throw new Error('invalid_response');
            }
            if (current !== revision[tool]) return;
            route = reply.recommendedRoute || route;
            render(reply, target, route, data);
            var resultContext = { route: route, result_status: reply.status, result_reason: reply.reason };
            track(calculate ? 'date_calculation_result' : 'checker_result', resultContext);
            if (calculate && reply.status === 'calculated' && completed.deadline !== current) {
                completed.deadline = current;
                track('date_calculation_complete', resultContext);
            }
            if (!calculate && reply.status !== 'invalid'
                    && !['passport_validity', 'onward_required', 'hainan_scope_required'].includes(reply.reason)
                    && completed.check !== current) {
                completed.check = current;
                track('checker_screening_complete', resultContext);
                if (reply.status === 'eligible') track('checker_complete', resultContext);
            }
            if (!calculate && reply.status === 'pending') track('checker_pending', resultContext);
        } catch (error) {
            if (current !== revision[tool]) return;
            render({
                status: 'pending',
                messageEn: 'The request could not be completed. Try again or review the official policy.',
                messageZh: '本次请求未完成。请重试或查阅官方政策。'
            }, target, route);
            if (!calculate) track('checker_error', { route: route, result_reason: 'request_failed' });
        } finally {
            window.clearTimeout(timeout);
            delete active[tool];
            button.disabled = false;
        }
    }

    function startCheck() {
        if (!started) {
            started = true;
            track('checker_start');
        }
    }
    // A date from the planner has no time. Require the traveller to supply both local times.
    function prefill(values) {
        function set(id, next) {
            const control=byId(id);
            if (control && next && (control.tagName!=='SELECT' || [...control.options].some(o=>o.value===next))) control.value=next;
        }
        if (!values.entryDate) return;
        if (tripType()==='transit') {
            for (const id of ['origin','destination','entryPort','exitPort']) set(id,values[id]);
            for (const [id,day] of [['transitArrival',values.entryDate],['transitDeparture',values.departureDate]]) {
                if (!day) {
                    byId(id).value='';
                    if (byId(id+'-time')) byId(id+'-time').value='';
                    continue;
                }
                const date=byId(id);
                if (!byId(id+'-time')) {
                    date.type='date';
                    date.placeholder='YYYY-MM-DD';
                    const time=document.createElement('input');
                    time.id=id+'-time';
                    time.type='time';
                    time.placeholder='HH:mm';
                    time.required=true;
                    time.setAttribute('aria-label',id==='transitArrival'?tr('Arrival time in China','抵达时间（中国时间）'):tr('Departure time in China','离境时间（中国时间）'));
                    date.after(time);
                }
                date.value=day;
                byId(id+'-time').value='';
            }
            byId('onward').checked=false;
        } else {
            tripForm.querySelector('[name=tripType][value=stay]').checked=true;
            set('entryDate',values.entryDate);
            useDepartureDate=!!values.departureDate;
            byId('departureDate').value=values.departureDate || '';
            byId('days').value='';
            byId('passportValid').checked=false;
            byId('hainanOnly').checked=false;
        }
        invalidate('check');
        showFields();
    }
    if (tripForm) {
        tripForm.addEventListener('input', function (event) {
            invalidate('check');
            if (event.target.id === 'regional-entry') {
                checkHainan = event.target.checked;
                byId('hainanOnly').checked = false;
                byId('baiyunTransfer').value = 'none';
            }
            if (event.target.name === 'tripType') {
                checkHainan = checkHainan && tripType() === 'stay';
                checkLongTransit = checkLongTransit && tripType() === 'transit';
                track('route_selected');
            }
            showFields();
            startCheck();
        });
        byId('duration-toggle').addEventListener('click', function () {
            useDepartureDate = !useDepartureDate;
            invalidate('check');
            showFields();
            byId(useDepartureDate ? 'departureDate' : 'days').focus();
        });
        byId('return-to-general').addEventListener('click', function () {
            checkHainan = false;
            byId('hainanOnly').checked = false;
            byId('baiyunTransfer').value = 'none';
            invalidate('check');
            showFields();
            checkButton.focus();
        });
        byId('return-to-short-transit').addEventListener('click', function () {
            checkLongTransit = false;
            invalidate('check');
            showFields();
            checkButton.focus();
        });
        tripForm.addEventListener('submit', function (event) {
            event.preventDefault();
            startCheck();
            submit('check');
        });
        showFields();
        var city = new URLSearchParams(window.location.search).get('city');
        if (city && byId('visitArea') && /^[a-z-]+$/.test(city) && city !== 'other') {
            byId('visitArea').value = city;
            if (!value('visitArea')) byId('visitArea').value = '';
        }
        byId('edit-check').onclick=function() {
            invalidate('check');
            tripForm.querySelector('[name=tripType]:checked').focus({preventScroll:true});
            tripForm.scrollIntoView({block:'start'});
        };
        window.ChinaTrip?.applyDates(tripForm,prefill);
        if (location.hash==='#eligibility-checker' && window.ChinaTrip) prefill(window.ChinaTrip.incoming);
        window.addEventListener('trip-continue',e=>{
            if (e.detail.hash==='#eligibility-checker') prefill(e.detail.data);
        });
        tripForm.hidden = false;
    } else {
        var checker = byId('eligibility-checker');
        checker.addEventListener('input', function () {
            page.code = value('nationality');
            byId('short-time-hint').hidden = Number(value('days')) <= 24;
            invalidate('check');
            startCheck();
        });
        var shortForm = byId('short-connection');
        shortForm.hidden = false;
        shortForm.addEventListener('submit', function (event) {
            event.preventDefault();
            startCheck();
            submit('check');
        });
    }
    if (deadlineForm) {
        deadlineForm.addEventListener('input', function () { invalidate('deadline'); });
        deadlineForm.addEventListener('submit', function (event) {
            event.preventDefault();
            submit('deadline');
        });
        deadlineForm.hidden = false;
    }

    var hashTarget = window.location.hash === '#stay-calculator' ? byId('stay-calculator')
        : window.location.hash === '#eligibility-checker' ? byId('eligibility-checker') : null;
    if (hashTarget) hashTarget.scrollIntoView({ block: 'start' });
    if ('IntersectionObserver' in window) {
        var observer = new IntersectionObserver(function (entries) {
            if (entries.some(function (entry) { return entry.isIntersecting; })) {
                track('checker_view');
                observer.disconnect();
            }
        });
        observer.observe(byId('eligibility-checker'));
    }
}());
