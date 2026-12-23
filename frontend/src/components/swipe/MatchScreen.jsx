import React from "react";
import {createPortal} from "react-dom";
import {AnimatePresence, motion} from "framer-motion";
import {useTranslation} from "react-i18next";
import RooftopScene from "@/components/landing/RooftopScene";
import {useModalA11y} from "@/lib/useModalA11y";
import {useScrollLock} from "@/lib/useScrollLock";

/**
 * "It's a match": the whole screen becomes the rooftop and the two ticket halves join. `film` null means closed.
 * Escape closes it. `children` are the buttons, `error` what went wrong with the last one.
 */
export default function MatchScreen({film, onClose, error, children}) {
    const {t} = useTranslation("swipe");
    const open = Boolean(film);
    const ref = useModalA11y(open, onClose);
    useScrollLock(open);
    return createPortal(
        <AnimatePresence>
            {open && (
                <motion.div key={film.imdbId} ref={ref} role="alertdialog" aria-modal="true" tabIndex={-1}
                            aria-labelledby="match-title" aria-describedby="match-film"
                            initial={{opacity: 0}} animate={{opacity: 1}} exit={{opacity: 0}}
                            transition={{duration: 0.2, ease: "easeOut"}}
                            className="fixed inset-0 z-[60] flex flex-col overflow-y-auto overscroll-contain bg-night lg:justify-end">
                    <div className="relative mt-auto max-h-[106vw] min-h-[14rem] flex-1 overflow-hidden lg:max-h-none lg:absolute lg:inset-0 lg:min-h-0">
                        <RooftopScene/>
                    </div>
                    <div className="relative mx-auto w-full max-w-7xl px-6 pb-[calc(1.5rem+env(safe-area-inset-bottom))] pt-5 text-center lg:px-8 lg:text-left lg:pb-20">
                        <h2 id="match-title" className="text-4xl font-bold text-foreground lg:text-6xl">{t("match.title")}</h2>
                        <div id="match-film" className="mb-5 mt-2 text-foreground lg:mb-7 lg:max-w-md lg:text-lg">
                            <p>{t("match.everyone")}</p>
                            <p className="line-clamp-2 text-lg font-bold lg:text-xl">{film.title}</p>
                        </div>
                        {error && <p role="alert" className="mb-3 text-sm text-destructive">{error}</p>}
                        <div className="mx-auto flex max-w-md flex-col gap-2.5 lg:mx-0 lg:max-w-none lg:flex-row">{children}</div>
                    </div>
                </motion.div>
            )}
        </AnimatePresence>, document.body);
}
