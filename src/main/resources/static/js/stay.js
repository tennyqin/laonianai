(() => {
    'use strict';
    const el = id => document.getElementById(id);
    const form = el('stay-plan-form');
    const country = form.elements.namedItem('country');
    const mode = () => el('plan-mode')?.value || 'direct';
    const history = el('plan-history'), rows = el('stay-rows'), confirm = el('history-confirmed');
    const context = el('plan-context'), result = el('stay-result'), button = form.querySelector('.stay-submit');
    const lang = document.documentElement.lang;
    const t = (en, zh) => lang === 'zh' ? zh : en;
    let active, revision = 0, completed = -1;

    function track(name, reply = {}) {
        window.visaTrack?.(name, {country_code:country.value,route:mode(),tool_task:'dates',
            result_status:reply.status,result_reason:reply.reason});
    }
    function add(parent, tag, text) {
        const node = document.createElement(tag);
        node.textContent = text;
        parent.append(node);
        return node;
    }
    function link(url, label, action = 'next_step_click') {
        const a = add(result, 'a', label);
        a.href = url;
        a.dataset.action = action;
        if (action==='checker_open' || url.includes('/articles/')) window.ChinaTrip?.forward(a,{
            entryDate:el('plan-entry').value,departureDate:el('plan-exit').value
        });
    }
    function update() {
        revision++;
        active?.abort();
        active = null;
        button.disabled = false;
        result.hidden = true;
        const bilateral = mode() === 'direct' && ['my','malaysia','thailand','th'].includes(country.value);
        history.hidden = history.disabled = !bilateral;
        context.hidden = mode() === 'direct' && !bilateral;
        if (mode() === 'hainan') {
            context.textContent = t('Only for direct entry and exit through Hainan ports and travel within Hainan. For Guangzhou transfers use the full trip checker.',
                '仅计算从海南开放口岸直接进出、全程在海南省内的行程。广州中转请使用完整行程核验。');
        } else if (mode() === 'transit240') {
            context.textContent = t('This estimates the calendar limit only. Check your onward ticket, ports and permitted travel area separately.',
                '只估算停留日期，另须核对联程客票、入出境口岸和活动范围。');
        } else if (bilateral) {
            context.textContent = t('Up to 30 days per visit and 90 days in any 180 days. Leaving and returning does not reset the total.',
                '单次最长30天，任意180天内累计不超过90天。离境再入境不会清零。');
        }
    }
    el('add-stay').addEventListener('click', () => {
        const row = add(rows, 'div', '');
        row.className = 'stay-row';
        for (const caption of [t('Earlier entry','上次入境'),t('Earlier exit','上次离境')]) {
            const input = add(add(row, 'label', caption),'input','');
            input.type = 'date';
            input.placeholder = 'YYYY-MM-DD';
            input.required = true;
            input.max = '2100-12-31';
        }
        const remove = add(row,'button',t('Remove','移除'));
        remove.type = 'button';
        remove.addEventListener('click', () => {row.remove();confirm.checked=false;update();el('add-stay').focus();});
        confirm.checked = false;
        update();
        row.querySelector('input').focus();
    });
    function render(reply) {
        result.replaceChildren();
        const {reason, latestDeparture, estimatedEnd, remaining, allowance, overBy} = reply;
        if (latestDeparture || estimatedEnd) {
            add(result,'strong', (estimatedEnd ? t('Conservative estimate • ','保守估算至 ') : t('Last day if fully granted • ','获准足额停留时的最后一天 ')) + (latestDeparture || estimatedEnd));
            add(result,'p',t('First counted day ','起算日 ') + reply.countingStart + t(' · Up to ',' · 本次最多 ') + allowance + t(' days',' 天'));
            if (overBy !== undefined) {
                const message = overBy > 0 ? t('Planned departure exceeds this projection by ','计划离境超出以上估算 ') + overBy + t(overBy === 1 ? ' day.' : ' days.',' 天。')
                    : t('Your planned departure falls within this projection.','计划离境日在以上估算范围内。');
                if (overBy > 0) add(result,'strong',message).className = 'warning';
                else add(result,'p',message);
            }
        } else {
            const reasons = {
                history_invalid: t('Check earlier stays. Each exit must be on or after entry and before this trip.', '请核对过往行程，离境日不能早于入境日，且须早于本次入境。'),
                dates: t('Please check your dates. Departure cannot precede entry.', '请核对日期，离境不能早于入境。'),
                policy_date_unconfirmed: t('This route is unconfirmed for your entry date.', '尚未确认该入境日期适用这项政策。'),
                no_balance: t('No days left in this estimate. Verify your record before travel.', '估算可用天数为零，出发前请向边检核对记录。'),
                agreement_verification: t('Check the specific agreement. We have not verified its counting rules.', '请查具体互免协定，本站尚未核实该协定计日方式。'),
                not_listed: t('No verified calculation for this passport and route. Check other entry options.', '该护照和路径暂无可核实的日期计算，请查其他入境方式。')
            };
            add(result,'strong',reasons[reason] || t('Review your details and check the official rules.', '请检查所填信息并核对官方规定。')).className='warning';
        }
        if (remaining !== undefined) {
            add(result,'p', t('Looking back to ','回溯至 ') + reply.windowStart + t(', earlier days counted ', '，此前计入 ') + reply.used +
                t(' · Remaining at entry ', ' 天 · 入境时累计剩余 ') + remaining + t(' days.',' 天。'));
            if (reply.estimate) add(result,'p',t('Thai agreement planning estimate only. Both entry and exit dates are counted, with 180 prior days checked conservatively. Confirm the actual dates at immigration.',
                '泰国协定仅提供保守估算。计入入境和离境两天，回看此前完整180天，请向边检确认实际计日和期限。'));
            if (reply.type === 'mutual' && !reply.estimate) add(result,'p', t('Malaysia requires an ordinary passport valid for at least six months. Days count from the day after entry.','马来西亚普通护照有效期须至少6个月，停留从入境次日起算。'));
        }
        if (country.value !== 'other') {
            const route = mode()==='transit240' ? 'transit240&purpose=transit' : mode();
            link('/country/'+encodeURIComponent(country.value)+'?lang='+lang+'&entryMode='+route+'#eligibility-checker',t('Check my full trip','核对完整行程'),'checker_open');
        } else link('/visa-guide?lang='+lang,t('Visa options','签证指南'));
        if (reply.source) link(reply.source,t('Official rules','官方规定'),'official_source_click');
        if (reply.countingSource || reply.cumulativeSource) link(reply.countingSource || reply.cumulativeSource,t('Counting rules','计日依据'),'official_source_click');
        const multiple = location.pathname.endsWith('/china-visafree-multiple-entry-rules');
        link('/articles/'+(multiple?'calculate-visafree-stay-days-china':'china-visafree-multiple-entry-rules')+'?lang='+lang,
            multiple ? t('How days are counted','计日示例') : t('Can I enter again?','再次入境怎么计算？'));
    }
    form.addEventListener('input', event => {
        if (event.target === country || event.target === el('plan-mode')) {
            rows.replaceChildren();
            confirm.checked = false;
        }
        if (rows.contains(event.target) || event.target === el('plan-entry')) confirm.checked = false;
        update();
    });
    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (active) return;
        const req = active = new AbortController();
        const timeout = setTimeout(()=>req.abort(),15000);
        const payload = {mode:mode(),entryDate:el('plan-entry').value,departureDate:el('plan-exit').value};
        if (!history.disabled) {
            payload.historyConfirmed = confirm.checked;
            payload.stays = [...rows.children].map(row => {
                const [start,end] = row.querySelectorAll('input');
                return {entryDate:start.value,departureDate:end.value};
            });
        }
        track('date_calculation_start');
        button.disabled = true;
        result.hidden = false;
        result.textContent=t('Calculating…','正在计算…');
        try {
            const response = await fetch('/api/eligibility/'+encodeURIComponent(country.value)+'/stay-plan',
                {method:'POST',cache:'no-store',headers:{'Content-Type':'application/json'},signal:req.signal,body:JSON.stringify(payload)});
            if (!response.ok) throw new Error();
            const reply = await response.json();
            if (active !== req) return;
            render(reply);
            if (['calculated','estimate'].includes(reply.status)) window.ChinaShare?.result(result,'date_result');
            if (!(reply.overBy > 0)) {
                window.ChinaTrip?.next(result,{code:country.value,route:mode(),data:payload,status:reply.status});
            }
            result.focus({preventScroll:true});
            result.scrollIntoView({block:'start'});
            track('date_calculation_result',reply);
            if (['calculated','estimate'].includes(reply.status) && revision !== completed) {
                completed = revision;
                track('date_calculation_complete',reply);
            }
        } catch {
            if (active===req) {
                result.textContent=t('Could not calculate. Try again or check the official source.', '计算暂未完成，请重试或核对官方规定。');
                track('date_calculation_error');
            }
        } finally {
            clearTimeout(timeout);
            if (active===req) {active=null;button.disabled=false;}
        }
    });
    form.querySelectorAll('.stay-js').forEach(label => label.hidden = false);
    el('plan-entry').disabled = false;
    button.textContent = t('Calculate my stay','计算停留期限');
    function applyDates(data) {
        if (!data?.entryDate) return;
        el('plan-entry').value=data.entryDate;
        el('plan-exit').value=data.departureDate || '';
        confirm.checked=false;
        update();
    }
    window.ChinaTrip?.applyDates(form,applyDates);
    if (location.hash!=='#eligibility-checker') applyDates(window.ChinaTrip?.incoming);
    window.addEventListener('trip-continue',e=>{
        if (e.detail.hash==='#stay-calculator') applyDates(e.detail.data);
    });
    update();
})();
