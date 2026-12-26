(() => {
    'use strict';
    const el = id => document.getElementById(id);
    const form = el('multi-trip'), result = el('journey-result');
    const field = key => el('trip-' + key);
    const lang = document.documentElement.lang;
    const tr = (en,zh) => lang === 'zh' ? zh : en;
    const orderedStops = new Set();
    const stops = () => {
        // Keep prefilled route order, then the order in which other stops were selected.
        const selected = [...form.querySelectorAll('[name=stop]:checked')].map(node => node.value);
        for (const stop of orderedStops) if (!selected.includes(stop)) orderedStops.delete(stop);
        for (const stop of selected) orderedStops.add(stop);
        return [...orderedStops];
    };
    const submit = form.querySelector('button[type=submit]');
    let active, revision = 0, completed = -1;

    function track(event, reason) {
        window.visaTrack?.(event,{tool_task:'city_trip',country_code:field('country').value,
            route:document.body.dataset.route || 'multi_city',result_reason:reason});
    }
    function utcDay(input) {
        // Some WebKit builds expose date controls as text. Validate the calendar
        // date before subtraction and never use the visitor's local time zone.
        const value = input.value;
        if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return NaN;
        const ms = Date.parse(value + 'T00:00:00Z');
        return Number.isFinite(ms) && new Date(ms).toISOString().slice(0,10) === value ? ms / 86400000 : NaN;
    }
    function syncDates() {
        const arrival = field('date'), departure = field('leave'), days = field('days');
        const first = utcDay(arrival), last = utcDay(departure);
        const invalidDate = tr('Use a valid date in YYYY-MM-DD format.', '请用 YYYY-MM-DD 格式填写有效日期。');
        arrival.setCustomValidity(arrival.value && !Number.isFinite(first) ? invalidDate : '');
        days.readOnly = !!departure.value;
        departure.setCustomValidity('');
        if (!departure.value) {
            if (!days.value) days.value = days.defaultValue;
            return;
        }
        if (!Number.isFinite(last)) {
            departure.setCustomValidity(invalidDate);
            days.value = '';
            return;
        }
        const count = last - first;
        const valid = Number.isInteger(count) && count >= 1 && count <= 365;
        days.value = valid ? count : '';
        if (arrival.value && !valid) {
            departure.setCustomValidity(tr('Choose a date 1–365 days after entry. Use the 24-hour tool for a same-day connection.',
                '离境日须在入境后1至365天。当天转机请使用24小时过境工具。'));
        }
    }
    function reset() {
        revision++;
        active?.abort();
        active = null;
        result.hidden = true;
        el('trip-inputs').hidden=false;
        el('edit-trip').hidden=true;
        submit.disabled = false;
        const cities = stops();
        field('island').hidden = !cities.length || cities.some(s => !['sanya','haikou'].includes(s));
        if (field('island').hidden) field('hainan').checked=false;
    }
    function text(tag,value,className) {
        const node = document.createElement(tag);
        node.textContent=value;
        if (className) node.className=className;
        result.append(node);
        return node;
    }
    function link(href,label) {
        const anchor=text('a',label+' →');
        anchor.href=href;
        anchor.dataset.action='next_step_click';
        if (href.includes('#eligibility-checker') || href.endsWith('#stay-calculator')) {
            window.ChinaTrip?.forward(anchor, {...currentTrip,departureDate:field('leave').value});
        }
    }
    let currentTrip;
    function render(data,trip) {
        currentTrip=trip;
        const home='/country/'+encodeURIComponent(trip.country)+'?lang='+lang;
        const message=reply=>lang==='zh'?reply.messageZh:reply.messageEn;
        result.replaceChildren();
        text('h3',tr('Your mainland itinerary','你的中国大陆行程'));
        text('p',[field('origin').selectedOptions[0].textContent,
            trip.cities.map(key=>form.querySelector('[value="'+key+'"][name=stop]').nextElementSibling.textContent).join(' → '),
            field('destination').selectedOptions[0].textContent].join(' → '));
        text('small',trip.entryDate + (field('leave').value ? ' → ' + field('leave').value : '') +
            ' · ' + trip.days + tr(Number(trip.days) === 1 ? ' counted day' : ' counted days',' 个计入日'));
        text('h4',tr('General entry','一般入境'));
        if (data.known) {
            text('p',message(data.direct),data.direct.status==='eligible'?'pass':'review');
            if (data.direct.latestDeparture) text('p',tr('Last day if granted the full stay · ','获准完整期限时的最后一天 · ')+data.direct.latestDeparture);
            if (data.direct.cumulativeDays) link(home+'#stay-calculator',tr('Check the 90/180-day balance','核算90/180天剩余额度'));
        } else text('p',tr('No general waiver is confirmed here. Check visa options and specific exemptions.','未确认一般免签，请核对签证和特殊豁免。'));
        text('h4',tr('240-hour transit','240小时过境'));
        if (!data.listed) {
            text('p',tr('No 240-hour listing confirmed for this passport.','此护照未确认在240小时过境名单内。'),'review');
        } else {
            const check=(ok,yes,no)=>text('p',(ok?'✓ ':'! ')+(ok?yes:no),ok?'pass':'review');
            check(data.available,tr('Passport listed for this date.','护照在该日期的适用名单内。'),tr('Policy not confirmed on this date.','该日期政策未确认。'));
            check(data.passportValid,tr('Passport validity confirmed by you.','你已确认证件有效。'),
                tr('Confirm passport validity for the trip and check any minimum remaining validity with border inspection.','请确认护照全程有效，并向边检核实剩余有效期要求。'));
            check(data.different,tr('Different countries or regions on either side.','前后国家或地区不同。'),
                tr('Returning to the same country or region fails the onward test, even via different cities.','前后同一国家或地区，即使城市不同也不符合第三地要求。'));
            const outside=data.outside.map(s=>form.querySelector('[name=stop][value="'+s+'"]').nextElementSibling.textContent);
            check(!outside.length,tr('Selected stops fall inside the designated areas. Check the route between them.','所选停留地均在允许区域内，仍须核对途经地。'),tr('Outside the permitted area · ','超出允许区域 · ')+outside.join(', '));
            check(data.duration,tr('Within 10 counted days.','未超过10个计入日。'),tr('Longer than the 240-hour limit.','超出240小时上限。'));
            check(data.onward,tr('Onward ticket confirmed by you.','你已确认后续客票。'),tr('Confirm your onward ticket, date and seat.','须确认后续客票、日期和座位。'));
            for (const port of ['entry','exit']) {
                const label=port==='entry'?tr('Entry port','入境口岸'):tr('Exit port','出境口岸');
                const state=data.ports[port];
                const hint=state==='guangdong'?tr('Verify the Guangdong port handles international departures.','广东其他开放口岸须另查国际出境服务。')
                    :state==='unknown'?tr('No match. Select or confirm a designated port.','未匹配，请核对指定口岸。')
                    :tr('Still to verify.','待核对。');
                check(state==='listed',label+tr(' is listed.','在名单内。'),label+' · '+hint);
            }
            if (data.transitStatus==='basic') text('p',tr('Basic route checks match. Confirm documents, onward travel and border permission before booking.','基础路线条件匹配，预订前仍须核实证件、联程客票及入境许可。'));
            if (data.transitEnd && data.transitStatus==='basic') {
                text('small',tr('If admitted for the full period, the reference last day is ','如获准完整期限，参考最后一天为 ')+data.transitEnd+tr(' (China time).','（中国时间）。'));
            }
            const firstCity=trip.cities.find(slug=>form.querySelector('[name=stop][value="'+slug+'"]').closest('details.journey-sides')===null);
            link(home+'&entryMode=transit240&purpose=transit'+(firstCity?'&city='+encodeURIComponent(firstCity):'')+'#eligibility-checker',tr('Check your actual transit times','核对实际过境时间'));
        }
        if (data.hainan && trip.cities.some(s=>['sanya','haikou'].includes(s))) {
            text('h4',tr('Hainan regional entry','海南区域免签'));
            text('p',data.island ? message(data.hainan) : tr('This regional waiver does not cover sightseeing outside Hainan.','区域免签不能覆盖海南以外的观光行程。'));
            if (data.island && data.conflictingPort) text('p',tr('A selected port is outside Hainan. For a Guangzhou Baiyun connection, check the separate rules effective February 1, 2027.','你选择了海南以外的口岸。经广州白云中转请另查2027年2月1日起的规定。'),'review');
            link(home+'&entryMode=hainan#eligibility-checker',tr('Hainan and Baiyun transfer rules','核对海南及白云中转条件'));
        }
        if (data.guilinGroup) {
            text('h4',tr('Guilin group travel','桂林旅游团'));
            text('p',tr('Up to six days in Guilin only. A Chinese travel agency must arrange and receive a group of at least two. Enter and leave together at Guilin Airport.','仅限桂林市内，最长6天。须由中国旅行社组织接待，至少2人，经桂林机场团进团出。'));
            link('/articles/asean-guilin-six-day-group-visa-free?lang='+lang,tr('Check Guilin group requirements','核对桂林组团条件'));
        }
        if (data.known) link(home,tr('Full passport rules and official sources','护照规定与官方来源'));
        link('/visa-guide?lang='+lang,tr('Visa alternatives','查看签证方案'));
        text('small',tr('Rules checked · ','政策核对 · ')+data.verified);
    }
    function applyValues(values) {
        if (!values?.entryDate) return;
        for (const key of ['origin','destination','entryPort','exitPort']) {
            if (values[key] && [...field(key).options].some(o=>o.value===values[key])) field(key).value=values[key];
        }
        field('date').value=values.entryDate;
        field('leave').value=values.departureDate || '';
        for (const key of ['valid','ticket','hainan']) field(key).checked=false;
        syncDates();
        reset();
    }
    el('edit-trip').onclick=()=>{
        reset();
        field('country').focus();
        form.scrollIntoView({block:'start'});
    };
    window.ChinaTrip?.applyDates(el('city-trip'),applyValues,form);
    applyValues(window.ChinaTrip?.incoming);
    field('date').addEventListener('input',syncDates);
    field('leave').addEventListener('input',syncDates);
    syncDates();
    form.addEventListener('input',reset);
    const quick=el('city-passport');
    if (quick) quick.addEventListener('change',()=>{ field('country').value=quick.value; reset(); });
    form.addEventListener('submit',async event=>{
        event.preventDefault();
        if (active) return;
        syncDates();
        if (!form.reportValidity()) return;
        const trip={cities:stops(),entryDate:field('date').value,days:field('days').value,
            passportValid:field('valid').checked,onward:field('ticket').checked,hainanOnly:field('hainan').checked};
        for (const key of ['country','origin','destination','entryPort','exitPort']) trip[key]=field(key).value;
        result.hidden=false;
        if (!trip.cities.length) {
            result.textContent=tr('Select at least one mainland stop.','请至少选择一个大陆停留地。');
            result.focus();
            return;
        }
        const controller=active=new AbortController();
        const timeout=setTimeout(()=>controller.abort(),18000);
        submit.disabled=true;
        result.textContent=tr('Checking…','正在核对…');
        track('city_trip_start');
        try {
            const response=await fetch('/api/city-trip',{method:'POST',cache:'no-store',signal:controller.signal,
                headers:{'Content-Type':'application/json'},body:JSON.stringify(trip)});
            if (!response.ok) throw new Error();
            const data=await response.json();
            if (active!==controller) return;
            if (data.status==='screened') {
                render(data,trip);
                window.ChinaShare?.result(result,'route_result');
                window.ChinaPlan?.saveTrip(result.querySelector('.share-result') || result,trip.cities,trip.entryDate,field('leave').value);
                el('trip-inputs').hidden=true;
                el('edit-trip').hidden=false;
                if (completed!==revision) {
                    track('checker_screening_complete','city_trip');
                    track('city_trip_complete',data.transitStatus || 'not_listed');
                    completed=revision;
                }
            } else result.textContent=tr('Check the passport, date, route and stay length.','请核对护照、日期、路线和停留天数。');
        } catch {
            if (active===controller) {
                result.textContent=tr('Could not check the route. Retry or review the official sources.','暂时未能核对。请重试或查官方来源。');
                track('city_trip_error');
            }
        } finally {
            clearTimeout(timeout);
            if (active===controller) {
                active=null;
                submit.disabled=false;
                result.focus({preventScroll:true});
                (el('edit-trip').hidden ? result : el('edit-trip')).scrollIntoView({block:'start'});
            }
        }
    });
    reset();
    form.hidden=false;
})();
