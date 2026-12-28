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
    if (isChecking || isSkipped) {
        return {isChecking, nextRuns: [], refusal: '', message: ''};
    }

    const {nextRuns = [], error: refusal} = data?.admin?.modulesManagement?.schedulePreview || {};
    // A check that failed refuses nothing: the server checks the expression again on save
    return {isChecking, nextRuns, refusal: refusal || '', message: refusal || (error ? t('label.scheduledUpdates.checkError') : '')};
};

const CronField = ({cron, timeZone, preview, inputRef, onChange}) => {
    const {t} = useTranslation('module-management-community');
    const uid = useId();
    const {isChecking, nextRuns, refusal, message} = preview;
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
                <div role="alert" id={`${uid}-error`} className={styles.fieldError} data-testid="scheduled-updates-cron-error">
                    {message && <Typography variant="body">{message}</Typography>}
                </div>
            </div>
            <div role="status" className={styles.runs} data-testid="scheduled-updates-next-runs">
                {isChecking && <Typography variant="body">{t('label.scheduledUpdates.checking')}</Typography>}
                {nextRuns.length > 0 && (
                    <>
                        <Typography variant="body">{t('label.scheduledUpdates.nextRuns')}</Typography>
                        <ul>
                            {nextRuns.map(run => (
                                <Typography key={run} variant="body" component="li"><time dateTime={run}>{formatRun(run)}</time></Typography>
                            ))}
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
        refusal: PropTypes.string.isRequired,
        message: PropTypes.string.isRequired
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

/** What the choice does that the user may not expect. A11y 4.1.3: the region stays, so a screen reader reads a warning that appears. */
const Warning = ({id, name}) => {
    const {t} = useTranslation('module-management-community');
    return (
        <div id={id} role="status" className={styles.warningRegion}>
            {name && (
                <Banner variant="warning"
                        className={styles.warning}
                        title={t(`label.scheduledUpdates.${name}Title`)}
                        data-testid={`scheduled-updates-warning-${name}`}
                >
                    <Typography variant="body">{t(`label.scheduledUpdates.${name}Message`)}</Typography>
                </Banner>
            )}
        </div>
    );
};

Warning.propTypes = {
    id: PropTypes.string.isRequired,
    name: PropTypes.string
};

const scheduleWarning = (isEnabled, securityOnly, settings) => {
    if (!isEnabled) {
        return undefined;
    }

    if (!securityOnly) {
        return 'allUpdates';
    }

    return settings.securityUpdatesRunning ? undefined : 'securityMissing';
};

const ScheduledUpdatesForm = ({settings, isSaving, onSavingChange, onClose}) => {
    const {t} = useTranslation('module-management-community');
    const {notify} = useNotifications();
    const announce = useAnnounce();
    const [isEnabled, setIsEnabled] = useState(Boolean(settings.cron));
    const [cron, setCron] = useState(settings.cron || PRESETS[0].cron);
    const [securityOnly, setSecurityOnly] = useState(settings.securityOnly);
    const [saveError, setSaveError] = useState('');
    const [save] = useMutation(SAVE_MUTATION);
    const uid = useId();
    const bodyRef = useRef(null);
    const inputRef = useRef(null);
    const preview = useSchedulePreview(cron, !isEnabled);

    const savedMessage = () => {
        if (!isEnabled) {
            return t('label.scheduledUpdates.savedOff');
        }

        return preview.nextRuns.length > 0 ?
            t('label.scheduledUpdates.savedOn', {date: formatRun(preview.nextRuns[0]), interpolation: {escapeValue: false}}) :
            t('label.scheduledUpdates.saved');
    };

    // A11y 2.4.3: the form replaces the loading state, whose focused button goes away
    useEffect(() => focusLater(() => bodyRef.current?.querySelector('input')), []);

    const handleSave = async () => {
        if (isSaving) {
            return;
        }

        if (preview.refusal) {
            focusLater(() => inputRef.current?.querySelector('input'));
            return;
        }

        setSaveError('');
        onSavingChange(true);
        try {
            await save({variables: {cron: isEnabled ? cron : '', securityOnly}});
            const message = savedMessage();
            notify(message, ['closeButton', 'closeAfter5s']);
            announce(message);
            onClose();
        } catch (e) {
            console.error('Error saving the scheduled updates:', e);
            setSaveError(t('label.scheduledUpdates.saveError', {reason: reasonOf(e), interpolation: {escapeValue: false}}));
        } finally {
            onSavingChange(false);
        }
    };

    return (
        <>
            <ModalBody ref={bodyRef} className={styles.body}>
                <Warning id={`${uid}-startup`} name={settings.updateOnModuleStartup ? 'startup' : undefined}/>
                <div role="alert" className={saveError ? styles.error : undefined} data-testid="scheduled-updates-save-error">{saveError}</div>
                <SwitchOption name="enabled" isChecked={isEnabled} onChange={setIsEnabled}/>
                {isEnabled && <CronField cron={cron} timeZone={settings.timeZone} preview={preview} inputRef={inputRef} onChange={setCron}/>}
                <Separator spacing="none"/>
                <SwitchOption name="securityOnly" isChecked={securityOnly} onChange={setSecurityOnly}/>
                <Warning id={`${uid}-warning`} name={scheduleWarning(isEnabled, securityOnly, settings)}/>
            </ModalBody>
            <ModalFooter>
                <Button variant="ghost" size="big" label={t('label.cancel')} isDisabled={isSaving} data-testid="scheduled-updates-cancel" onClick={onClose}/>
                <Button variant="default"
                        size="big"
                        color="accent"
                        label={isSaving ? t('label.scheduledUpdates.saving') : t('label.scheduledUpdates.save')}
                        aria-describedby={`${uid}-startup ${uid}-warning`}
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
    isSaving: PropTypes.bool.isRequired,
    onSavingChange: PropTypes.func.isRequired,
    onClose: PropTypes.func.isRequired
};

/** The schedule that installs the updates, opened from the ⋮ menu of the action bar. */
export const ScheduledUpdatesDialog = ({isOpen, onClose}) => {
    const {t} = useTranslation('module-management-community');
    // Read again at each opening: another administrator, or an edit of the file, can change them
    const {data, error, loading} = useQuery(SCHEDULED_UPDATES_QUERY, {skip: !isOpen, fetchPolicy: 'no-cache'});
    const [isSaving, setIsSaving] = useState(false);
    const settings = loading ? undefined : data?.admin?.modulesManagement?.scheduledUpdates;

    return (
        <Modal isOpen={isOpen}
               size="medium"
               aria-labelledby={TITLE_ID}
               data-testid="scheduled-updates-dialog"
               onOpenChange={open => !open && !isSaving && onClose()}
        >
            <>
                <ModalHeader id={TITLE_ID} title={t('label.scheduledUpdates.title')}>
                    {t('label.scheduledUpdates.subtitle')}
                </ModalHeader>
                {settings ? <ScheduledUpdatesForm settings={settings} isSaving={isSaving} onSavingChange={setIsSaving} onClose={onClose}/> : (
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
