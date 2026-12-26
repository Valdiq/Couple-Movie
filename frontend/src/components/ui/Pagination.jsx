import {useTranslation} from "react-i18next";
import React from "react";
import {flushSync} from "react-dom";
import {ChevronLeft, ChevronRight} from "lucide-react";

/** @param topRef the top of the list: a new page starts there, not where the buttons were */
export default function Pagination({currentPage, totalPages, onPageChange, topRef}) {
    const {t} = useTranslation();
    const goTo = (page) => {
        // Render the new page first: the list may get shorter, and the browser would clamp an earlier scroll. The jump
        // is instant, because phones drop a smooth scroll when the content under it changes.
        flushSync(() => onPageChange(page));
        topRef?.current?.scrollIntoView?.({block: "start", behavior: "instant"});
        // Keyboard and screen reader users continue from the list when the page made its top focusable (tabIndex -1).
        topRef?.current?.focus?.({preventScroll: true});
    };
    if (totalPages <= 1) return null;

    const getPageNumbers = () => {
        const pages = [];
        const maxVisible = 7;

        if (totalPages <= maxVisible) {
            for (let i = 1; i <= totalPages; i++) pages.push(i);
        } else {
            pages.push(1);
            if (currentPage > 3) pages.push("...");

            const start = Math.max(2, currentPage - 1);
            const end = Math.min(totalPages - 1, currentPage + 1);
            for (let i = start; i <= end; i++) pages.push(i);

            if (currentPage < totalPages - 2) pages.push("...");
            pages.push(totalPages);
        }
        return pages;
    };

    return (
        <div className="flex items-center justify-center gap-1 mt-8">
            <button
                onClick={() => goTo(currentPage - 1)}
                disabled={currentPage === 1}
                aria-label={t("pagination.previous")}
                className="p-2 rounded-lg bg-secondary text-secondary-foreground hover:bg-secondary/80 disabled:opacity-30 disabled:cursor-not-allowed transition-colors"
            >
                <ChevronLeft className="w-4 h-4"/>
            </button>

            {getPageNumbers().map((page, index) =>
                    page === "..." ? (
                        <span key={`dots-${index}`} className="px-0.5 text-muted-foreground min-[380px]:px-2">
            ...
          </span>
                    ) : (
                        <button
                            key={page}
                            onClick={() => goTo(page)}
                            aria-label={t("pagination.page", {page})}
                            aria-current={currentPage === page ? "page" : undefined}
                            className={`min-w-7 h-9 min-[380px]:min-w-9 rounded-lg text-sm font-medium transition-all ${currentPage === page
                                ? "bg-primary text-primary-foreground"
                                : "bg-secondary text-secondary-foreground hover:bg-secondary/80"
                            }`}
                        >
                            {page}
                        </button>
                    )
            )}

            <button
                onClick={() => goTo(currentPage + 1)}
                disabled={currentPage === totalPages}
                aria-label={t("pagination.next")}
                className="p-2 rounded-lg bg-secondary text-secondary-foreground hover:bg-secondary/80 disabled:opacity-30 disabled:cursor-not-allowed transition-colors"
            >
                <ChevronRight className="w-4 h-4"/>
            </button>
        </div>
    );
}
