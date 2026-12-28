import React, {useEffect, useId, useRef, useState} from 'react';
import * as PropTypes from 'prop-types';
import {useMutation, useQuery} from '@apollo/client';
import gql from 'graphql-tag';
import {useTranslation} from 'react-i18next';
import {Banner, Button, Input, Loader, Modal, ModalBody, ModalFooter, ModalHeader, Separator, Switch, Typography} from '@jahia/moonstone';
import {useNotifications} from './notifications/NotificationProvider';
import {useAnnounce} from './StatusAnnouncer';
import {focusLater} from './dialogFocus';
import styles from './ScheduledUpdatesDialog.module.scss';

const SCHEDULED_UPDATES_QUERY = gql`query ScheduledUpdates {
    admin { modulesManagement { scheduledUpdates { cron securityOnly timeZone securityUpdatesRunning updateOnModuleStartup } } }
}`;

const SCHEDULE_PREVIEW_QUERY = gql`query SchedulePreview($cron: String!) {
    admin { modulesManagement { schedulePreview(cron: $cron) { nextRuns error } } }
}`;

const SAVE_MUTATION = gql`mutation SaveScheduledUpdates($cron: String!, $securityOnly: Boolean!) {
    admin { modulesManagement { saveScheduledUpdates(cron: $cron, securityOnly: $securityOnly) { cron securityOnly } } }
}`;

const PRESETS = [
    {key: 'presetWeekly', cron: '0 0 3 ? * SUN'},
    {key: 'presetDaily', cron: '0 0 3 * * ?'}
];

const TITLE_ID = 'scheduled-updates-title';
// The check of the expression waits for the user to stop typing
const PREVIEW_DELAY = 400;

const reasonOf = error => error.graphQLErrors?.[0]?.message || error.message;

/** A run in the time of the server, whatever the time zone of the browser: the offset of the ISO date is left out. */
const formatRun = run => new Intl.DateTimeFormat('en-GB', {dateStyle: 'full', timeStyle: 'short', timeZone: 'UTC'})
    .format(new Date(`${run.slice(0, 16)}Z`));

const useDebounced = (value, delay) => {
    const [debounced, setDebounced] = useState(value);
    useEffect(() => {
        const timer = setTimeout(() => setDebounced(value), delay);
        return () => clearTimeout(timer);
    }, [value, delay]);
    return debounced;
};

/** The next runs of the expression, or why it is refused. The server checks it, as it does on save. */
const useSchedulePreview = (cron, isSkipped) => {
    const {t} = useTranslation('module-management-community');
    const checkedCron = useDebounced(cron, PREVIEW_DELAY);
    const {data, error, loading} = useQuery(SCHEDULE_PREVIEW_QUERY, {
        variables: {cron: checkedCron},
        skip: isSkipped,
        fetchPolicy: 'no-cache'
    });
    const isChecking = !isSkipped && (loading || checkedCron !== cron);
    const preview = isChecking || isSkipped ? undefined : data?.admin?.modulesManagement?.schedulePreview;
    const checkError = error ? t('label.scheduledUpdates.checkError') : '';
    return {isChecking, nextRuns: preview?.nextRuns || [], refusal: preview?.error || (isChecking || isSkipped ? '' : checkError)};
};

const CronField = ({cron, timeZone, preview, inputRef, onChange}) => {
    const {t} = useTranslation('module-management-community');
    const uid = useId();
    const {isChecking, nextRuns, refusal} = preview;
    return (
        <div className={styles.schedule}>
            <div role="group" aria-label={t('label.scheduledUpdates.presets')} className={styles.presets}>
                {PRESETS.map(preset => (
                    <Button key={preset.key}
                            variant="outlined"
                            color="accent"
                            label={t(`label.scheduledUpdates.${preset.key}`)}
                            data-testid={`scheduled-updates-${preset.key}`}
                            onClick={() => onChange(preset.cron)}/>
                ))}
            </div>
            <div ref={inputRef} className={styles.field}>
                <label htmlFor={`${uid}-cron`}>
                    <Typography variant="body" component="span">{t('label.scheduledUpdates.cron')}</Typography>
                </label>
                <Input id={`${uid}-cron`}
                       size="big"
                       value={cron}
                       aria-describedby={`${uid}-help ${uid}-error`}
                       aria-invalid={Boolean(refusal)}
                       aria-required="true"
                       autoComplete="off"
                       spellCheck={false}
                       data-testid="scheduled-updates-cron"
                       onChange={event => onChange(event.target.value)}/>
                <Typography variant="caption" id={`${uid}-help`} className={styles.secondary}>
                    {t('label.scheduledUpdates.cronHelp', {timeZone, interpolation: {escapeValue: false}})}
                </Typography>
                {/* A11y 4.1.3: both regions stay in the page, so a screen reader reads each change */}
                <div role="alert" id={`${uid}-error`} className={styles.fieldError} data-testid="scheduled-updates-cron-error">{refusal}</div>
            </div>
            <div role="status" className={styles.runs} data-testid="scheduled-updates-next-runs">
                {isChecking && <Typography variant="body">{t('label.scheduledUpdates.checking')}</Typography>}
                {nextRuns.length > 0 && (
                    <>
                        <Typography variant="body">{t('label.scheduledUpdates.nextRuns')}</Typography>
                        <ul>
                            {nextRuns.map(run => <li key={run}><time dateTime={run}>{formatRun(run)}</time></li>)}
                        </ul>
                    </>
                )}
            </div>
        </div>
    );
};

CronField.propTypes = {
    cron: PropTypes.string.isRequired,
    timeZone: PropTypes.string.isRequired,
    preview: PropTypes.shape({
        isChecking: PropTypes.bool.isRequired,
        nextRuns: PropTypes.arrayOf(PropTypes.string).isRequired,
        refusal: PropTypes.string.isRequired
    }).isRequired,
    inputRef: PropTypes.object.isRequired,
    onChange: PropTypes.func.isRequired
};

const SwitchOption = ({name, isChecked, onChange}) => {
    const {t} = useTranslation('module-management-community');
    const descriptionId = useId();
    return (
        <div className={styles.field}>
            <label className={styles.switchLabelRow}>
                <Switch checked={isChecked}
                        aria-describedby={descriptionId}
                        data-testid={`scheduled-updates-${name}`}
                        onChange={(event, value, checked) => onChange(checked)}/>
                <Typography variant="body" component="span">{t(`label.scheduledUpdates.${name}`)}</Typography>
            </label>
            <Typography variant="caption" id={descriptionId} className={styles.secondary}>{t(`label.scheduledUpdates.${name}Desc`)}</Typography>
        </div>
    );
};

SwitchOption.propTypes = {
    name: PropTypes.string.isRequired,
    isChecked: PropTypes.bool.isRequired,
    onChange: PropTypes.func.isRequired
};

/** What the choices of the form do that the user may not expect. */
const Warnings = ({isEnabled, securityOnly, settings}) => {
    const {t} = useTranslation('module-management-community');
    const warnings = [
        {key: 'allUpdates', isShown: isEnabled && !securityOnly},
        {key: 'securityMissing', isShown: isEnabled && securityOnly && !settings.securityUpdatesRunning},
        {key: 'startup', isShown: settings.updateOnModuleStartup}
    ];
    return warnings.filter(({isShown}) => isShown).map(({key}) => (
        <Banner key={key} variant="warning" title={t(`label.scheduledUpdates.${key}Title`)} data-testid={`scheduled-updates-warning-${key}`}>
            {t(`label.scheduledUpdates.${key}Message`)}
        </Banner>
    ));
};

Warnings.propTypes = {
    isEnabled: PropTypes.bool.isRequired,
    securityOnly: PropTypes.bool.isRequired,
    settings: PropTypes.shape({
        securityUpdatesRunning: PropTypes.bool,
        updateOnModuleStartup: PropTypes.bool
    }).isRequired
};

const ScheduledUpdatesForm = ({settings, onClose}) => {
    const {t} = useTranslation('module-management-community');
    const {notify} = useNotifications();
    const announce = useAnnounce();
    const [isEnabled, setIsEnabled] = useState(Boolean(settings.cron));
    const [cron, setCron] = useState(settings.cron || PRESETS[0].cron);
    const [securityOnly, setSecurityOnly] = useState(settings.securityOnly);
    const [saveError, setSaveError] = useState('');
    const [save, {loading: isSaving}] = useMutation(SAVE_MUTATION);
    const inputRef = useRef(null);
    const preview = useSchedulePreview(cron, !isEnabled);

    const handleSave = async () => {
        if (isSaving) {
            return;
        }

        if (preview.refusal) {
            focusLater(() => inputRef.current?.querySelector('input'));
            return;
        }

        setSaveError('');
        try {
            await save({variables: {cron: isEnabled ? cron : '', securityOnly}});
            const message = isEnabled && preview.nextRuns.length > 0 ?
                t('label.scheduledUpdates.savedOn', {date: formatRun(preview.nextRuns[0]), interpolation: {escapeValue: false}}) :
                t('label.scheduledUpdates.savedOff');
            notify(message, ['closeButton', 'closeAfter5s']);
            announce(message);
            onClose();
        } catch (e) {
            console.error('Error saving the scheduled updates:', e);
            setSaveError(t('label.scheduledUpdates.saveError', {reason: reasonOf(e), interpolation: {escapeValue: false}}));
        }
    };

    return (
        <>
            <ModalBody className={styles.body}>
                <div role="alert" className={saveError ? styles.error : undefined} data-testid="scheduled-updates-save-error">{saveError}</div>
                <SwitchOption name="enabled" isChecked={isEnabled} onChange={setIsEnabled}/>
                {isEnabled && <CronField cron={cron} timeZone={settings.timeZone} preview={preview} inputRef={inputRef} onChange={setCron}/>}
                <Separator spacing="none"/>
                <SwitchOption name="securityOnly" isChecked={securityOnly} onChange={setSecurityOnly}/>
                <Warnings isEnabled={isEnabled} securityOnly={securityOnly} settings={settings}/>
            </ModalBody>
            <ModalFooter>
                <Button variant="ghost" size="big" label={t('label.cancel')} data-testid="scheduled-updates-cancel" onClick={onClose}/>
                <Button variant="default"
                        size="big"
                        color="accent"
                        label={isSaving ? t('label.scheduledUpdates.saving') : t('label.scheduledUpdates.save')}
                        aria-disabled={isSaving || preview.isChecking || undefined}
                        data-testid="scheduled-updates-save"
                        onClick={preview.isChecking ? undefined : handleSave}/>
            </ModalFooter>
        </>
    );
};

ScheduledUpdatesForm.propTypes = {
    settings: PropTypes.shape({
        cron: PropTypes.string.isRequired,
        securityOnly: PropTypes.bool,
        timeZone: PropTypes.string.isRequired,
        securityUpdatesRunning: PropTypes.bool,
        updateOnModuleStartup: PropTypes.bool
    }).isRequired,
    onClose: PropTypes.func.isRequired
};

/** The schedule that installs the updates, opened from the ⋮ menu of the action bar. */
export const ScheduledUpdatesDialog = ({isOpen, onClose}) => {
    const {t} = useTranslation('module-management-community');
    // Read again at each opening: another administrator, or an edit of the file, can change them
    const {data, error, loading} = useQuery(SCHEDULED_UPDATES_QUERY, {skip: !isOpen, fetchPolicy: 'no-cache'});
    const settings = loading ? undefined : data?.admin?.modulesManagement?.scheduledUpdates;

    return (
        <Modal isOpen={isOpen}
               size="medium"
               aria-labelledby={TITLE_ID}
               data-testid="scheduled-updates-dialog"
               onOpenChange={open => !open && onClose()}
        >
            <>
                <ModalHeader id={TITLE_ID} title={t('label.scheduledUpdates.title')}>
                    {t('label.scheduledUpdates.subtitle')}
                </ModalHeader>
                {settings ? <ScheduledUpdatesForm settings={settings} onClose={onClose}/> : (
                    <>
                        <ModalBody className={styles.body}>
                            <div role="alert" className={error ? styles.error : undefined}>
                                {error && t('label.scheduledUpdates.loadError', {reason: reasonOf(error), interpolation: {escapeValue: false}})}
                            </div>
                            {!error && <Loader size="big" aria-label={t('label.loading')}/>}
                        </ModalBody>
                        <ModalFooter>
                            <Button variant="ghost" size="big" label={t('label.cancel')} onClick={onClose}/>
                        </ModalFooter>
                    </>
                )}
            </>
        </Modal>
    );
};

ScheduledUpdatesDialog.propTypes = {
    isOpen: PropTypes.bool.isRequired,
    onClose: PropTypes.func.isRequired
};
