import React, {useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState} from 'react';
import * as PropTypes from 'prop-types';
import {Banner, Button, ButtonToggle, Chip, Modal, ModalBody, ModalFooter, ModalHeader, Typography} from '@jahia/moonstone';
import {useTranslation} from 'react-i18next';
import styles from './DryRunResultDialog.module.scss';

const SUBTITLE_ID = 'dryrun-result-dialog-subtitle';
const LIMIT_WARNING_ID = 'dryrun-result-dialog-limit-warning';

const drawTerminator = () => `YAML_${window.crypto.getRandomValues(new Uint32Array(1))[0].toString(16).padStart(8, '0')}`;

const buildCurlCommand = yamlScript => {
    const host = window.location.origin;
    const body = yamlScript || '';
    // The terminator is random, and the body as a terminal shows it does not hold it
    const visible = Array.from(body).filter(c => (c >= ' ' && c !== '\u007f') || c === '\n' || c === '\t').join('');
    let terminator = drawTerminator();
    while (visible.includes(terminator)) {
        terminator = drawTerminator();
    }

    const lastLineEnd = body === '' || body.endsWith('\n') ? '' : '\n';
    return `curl -s -u "<user>:<password>" \\
  -X POST "${host}/modules/api/provisioning" \\
  -H "Content-Type: application/yaml" \\
  --data-binary @- <<'${terminator}'\n${body}${lastLineEnd}${terminator}`;
};

const writeToClipboard = text => {
    if (!navigator.clipboard?.writeText) {
        return Promise.reject(new Error('Clipboard API unavailable'));
    }

    return navigator.clipboard.writeText(text);
};

export const DryRunResultDialog = ({isOpen, onClose, modules, yamlScript, skipped, unchecked, limitWarning, title}) => {
    const {t} = useTranslation('module-management-community');
    const [viewMode, setViewMode] = useState('yaml'); // 'yaml' | 'curl'
    const [copyMessage, setCopyMessage] = useState('');
    const copyTimer = useRef(null);

    const curlCommand = useMemo(() => buildCurlCommand(yamlScript), [yamlScript]);
    const isYaml = viewMode === 'yaml';
    const activeContent = isYaml ? yamlScript : curlCommand;

    const clearCopyTimer = () => {
        if (copyTimer.current) {
            clearTimeout(copyTimer.current);
            copyTimer.current = null;
        }
    };

    useEffect(() => clearCopyTimer, []);

    const showMessage = useCallback(message => {
        // Empty the region first, so a second identical message is announced again
        clearCopyTimer();
        setCopyMessage('');
        copyTimer.current = setTimeout(() => setCopyMessage(message), 100);
    }, []);

    const handleCopy = useCallback(() => {
        const successMessage = isYaml ? t('label.dryRun.dialog.copiedYaml') : t('label.dryRun.dialog.copiedCurl');
        writeToClipboard(activeContent).then(
            () => showMessage(successMessage),
            () => showMessage(t('label.dryRun.dialog.copyFailed'))
        );
    }, [activeContent, isYaml, t, showMessage]);

    const handleDownload = useCallback(() => {
        const fileName = isYaml ? 'provisioning.yaml' : 'deploy.sh';
        const blob = new Blob([activeContent], {type: isYaml ? 'text/yaml' : 'text/x-sh'});
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = fileName;
        a.click();
        URL.revokeObjectURL(url);
        showMessage(t('label.dryRun.dialog.downloaded', {file: fileName}));
    }, [activeContent, isYaml, t, showMessage]);

    const handleViewChange = mode => {
        setViewMode(mode);
        clearCopyTimer();
        setCopyMessage('');
    };

    // Reset to yaml view each time the dialog opens, before it paints
    useLayoutEffect(() => {
        if (isOpen) {
            setViewMode('yaml');
            clearCopyTimer();
            setCopyMessage('');
        }
    }, [isOpen]);

    return (
        <Modal isOpen={isOpen}
               size="full"
               className={styles.modal}
               aria-labelledby={undefined}
               aria-label={title || t('label.dryRun.dialog.title')}
               aria-describedby={limitWarning ? `${SUBTITLE_ID} ${LIMIT_WARNING_ID}` : SUBTITLE_ID}
               data-testid="dryrun-result-dialog"
               onOpenChange={open => !open && onClose()}
        >
            <>
                {/* The header wraps the title and the subtitle: the dialog takes the title as name, the subtitle as description */}
                <ModalHeader title={title || t('label.dryRun.dialog.title')}>
                    <span id={SUBTITLE_ID}>{t('label.dryRun.dialog.subtitle', {count: modules?.length ?? 0})}</span>
                </ModalHeader>

                <ModalBody>
                    {/* The text starts with "Warning:", so the cue is not the colour only; the dialog reads it as part of its description */}
                    {limitWarning && (
                        <div id={LIMIT_WARNING_ID} className={styles.skipped} data-testid="dryrun-limit-warning">
                            <Banner variant="warning" title={t('label.dryRun.dialog.limitWarning')}>
                                <p>{limitWarning}</p>
                            </Banner>
                        </div>
                    )}
                    {skipped?.length > 0 && (
                        <div className={styles.skipped} data-testid="dryrun-skipped-updates">
                            <Typography variant="body" weight="bold">
                                {t('label.dryRun.dialog.skipped', {count: skipped.length})}
                            </Typography>
                            <ul>
                                {skipped.map(s => (
                                    <li key={s.module}>
                                        <Typography variant="body">{s.module}: {s.reason}</Typography>
                                    </li>
                                ))}
                            </ul>
                        </div>
                    )}
                    {unchecked?.length > 0 && (
                        <div className={styles.skipped} data-testid="dryrun-unchecked-updates">
                            <Typography variant="body" weight="bold">
                                {t('label.dryRun.dialog.unchecked', {count: unchecked.length})}
                            </Typography>
                            <ul>
                                {unchecked.map(s => (
                                    <li key={s.module}>
                                        <Typography variant="body">{s.module}: {s.reason}</Typography>
                                    </li>
                                ))}
                            </ul>
                        </div>
                    )}
                    {(!modules || modules.length === 0) ? (
                        <Typography variant="body">
                            {t(skipped?.length > 0 ? 'label.dryRun.dialog.noApplicableUpdates' : 'label.dryRun.dialog.noUpdates')}
                        </Typography>
                    ) : (
                        <>
                            {/* Module chips */}
                            <div className={styles.moduleList}>
                                {modules.map(m => (
                                    <Chip key={m} label={m} color="default"/>
                                ))}
                            </div>

                            {/* Header: view toggle + actions */}
                            <div className={styles.yamlHeader}>
                                {/* A11y A-015: each ButtonToggle communicates its state with aria-pressed */}
                                <div className={styles.viewToggle}>
                                    <ButtonToggle label="YAML"
                                                  isPressed={isYaml}
                                                  onClick={() => handleViewChange('yaml')}/>
                                    <ButtonToggle label="cURL"
                                                  isPressed={!isYaml}
                                                  onClick={() => handleViewChange('curl')}/>
                                </div>

                                {/* Action buttons: the copy label names what it copies */}
                                <div className={styles.yamlActions}>
                                    <Button
                                        variant="ghost"
                                        size="small"
                                        label={isYaml ? t('label.dryRun.dialog.copy') : t('label.dryRun.dialog.copyCurl')}
                                        onClick={handleCopy}
                                    />
                                    <Button
                                        variant="ghost"
                                        size="small"
                                        label={isYaml ?
                                            t('label.dryRun.dialog.download') :
                                            t('label.dryRun.dialog.downloadSh')}
                                        onClick={handleDownload}
                                    />
                                </div>
                            </div>

                            {/* Copy and download result: visible, and announced politely */}
                            <div role="status" className={styles.copyStatus}>
                                {copyMessage}
                            </div>

                            {/* cURL hint */}
                            {!isYaml && (
                                <Typography isItalic variant="caption" className={styles.curlHint}>
                                    {t('label.dryRun.dialog.curlHint')}
                                </Typography>
                            )}

                            {/* A11y A-028: labelled, keyboard-scrollable code block */}
                            <pre className={styles.yaml}
                                 role="region"
                                 tabIndex={0}
                                 aria-label={isYaml ? t('label.dryRun.dialog.yamlAriaLabel') : t('label.dryRun.dialog.curlAriaLabel')}
                            >{activeContent}
                            </pre>
                        </>
                    )}
                </ModalBody>

                <ModalFooter>
                    <Button variant="outlined"
                            size="big"
                            color="accent"
                            label={t('label.close')}
                            onClick={onClose}/>
                </ModalFooter>
            </>
        </Modal>
    );
};

DryRunResultDialog.propTypes = {
    isOpen: PropTypes.bool.isRequired,
    onClose: PropTypes.func.isRequired,
    modules: PropTypes.arrayOf(PropTypes.string),
    yamlScript: PropTypes.string,
    skipped: PropTypes.arrayOf(PropTypes.shape({
        module: PropTypes.string.isRequired,
        reason: PropTypes.string.isRequired
    })),
    unchecked: PropTypes.arrayOf(PropTypes.shape({
        module: PropTypes.string.isRequired,
        reason: PropTypes.string.isRequired
    })),
    // Set when the dry run found more modules than the update limit: the real run will be refused
    limitWarning: PropTypes.string,
    title: PropTypes.string
};
