import React, {createContext, useContext, useEffect, useMemo, useRef, useState} from 'react';
import {createPortal} from 'react-dom';
import * as PropTypes from 'prop-types';
import {useTranslation} from 'react-i18next';
import {Button, Close, Typography} from '@jahia/moonstone';
import styles from './NotificationProvider.module.scss';

/** The delay of the 'closeAfter5s' option. */
const AUTO_CLOSE_DELAY = 5000;
const CLOSED = Object.freeze({message: '', isOpen: false, options: Object.freeze([])});

const NotificationContext = createContext(null);

/**
 * The notification context of the module: notify(message, options) and closeNotification().
 * It replaces useNotifications of @jahia/react-material, which app-shell 4 no longer provides, with the same
 * options: 'closeButton' shows a close button, 'closeAfter5s' closes the notice after 5 seconds, and
 * 'noAutomaticClose' keeps it open until its close button is used. A second notify replaces the first.
 */
export const useNotifications = () => useContext(NotificationContext);

/** Holds one notice, shown at the bottom left of the screen as the Snackbar of @jahia/react-material was. */
export const NotificationProvider = ({children}) => {
    const {t} = useTranslation('module-management-community', {useSuspense: false});
    const [notification, setNotification] = useState(CLOSED);
    const noticeRef = useRef(null);

    const context = useMemo(() => ({
        notify: (message, options) => setNotification({
            message,
            isOpen: true,
            options: Array.isArray(options) ? [...options] : []
        }),
        closeNotification: () => setNotification(CLOSED)
    }), []);

    const {message, isOpen, options} = notification;
    const isKeptOpen = options.includes('noAutomaticClose');
    const hasAutoClose = options.includes('closeAfter5s') && !isKeptOpen;

    // Each notify restarts the delay, as the notice it replaces had its own
    useEffect(() => {
        if (!isOpen || !hasAutoClose) {
            return undefined;
        }

        const timer = setTimeout(context.closeNotification, AUTO_CLOSE_DELAY);
        return () => clearTimeout(timer);
    }, [notification, isOpen, hasAutoClose, context]);

    // A click outside the notice closes it, as with the Snackbar, unless the notice is kept open
    useEffect(() => {
        if (!isOpen || isKeptOpen) {
            return undefined;
        }

        const onClickAway = event => {
            if (noticeRef.current && !noticeRef.current.contains(event.target)) {
                context.closeNotification();
            }
        };

        // Listen from the next task, so that the click that triggered notify() does not close the notice
        const timer = setTimeout(() => document.addEventListener('click', onClickAway));
        return () => {
            clearTimeout(timer);
            document.removeEventListener('click', onClickAway);
        };
    }, [notification, isOpen, isKeptOpen, context]);

    return (
        <>
            <NotificationContext.Provider value={context}>
                {children}
            </NotificationContext.Provider>
            {/* The live region stays in the DOM, so that a screen reader reads each new notice. It is portalled to
                the body, as the Snackbar was, because the isolated root of the screen would keep it under a Modal. */}
            {createPortal(
                <div ref={noticeRef} role="status" className={isOpen ? styles.notification : styles.closed} data-testid="notification">
                    {isOpen && (
                        <>
                            <Typography className={styles.message}>{message}</Typography>
                            {options.includes('closeButton') && (
                                <Button isReversed
                                        variant="ghost"
                                        icon={<Close/>}
                                        aria-label={t('label.close')}
                                        onClick={context.closeNotification}/>
                            )}
                        </>
                    )}
                </div>,
                document.body
            )}
        </>
    );
};

NotificationProvider.propTypes = {
    children: PropTypes.node
};

export default NotificationProvider;
