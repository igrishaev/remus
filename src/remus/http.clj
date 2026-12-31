(ns remus.http
  (:require
   [clojure.string :as str])
  (:import
   [java.io Closeable IOException]))


(def opt-default
  {:as :stream
   :throw false
   :headers {"accept-encoding" ["gzip" "deflate"]}})


(def RSS_MIME_TYPES
  #{"application/rss+xml"
    "application/rdf+xml"
    "application/atom+xml"
    "application/xml"
    "text/xml"})


(defn get-charset
  [request]
  (when-let [content-type
             (some-> request
                     :headers
                     (get "content-type"))]
    (-> #"(?i)charset=([a-zA-Z0-9-_]+)"
        (re-find content-type)
        (second))))


(defn get-mime-type [content-type]
  (some-> content-type
          (str/split #";")
          first
          str/trim
          str/lower-case))


(defn get-content-type [response]
  (some-> response
          :headers
          (get "content-type")
          get-mime-type))


(defn response-200? [status]
  (= status 200))


(defn response-304? [status]
  (= status 304))


(defn response-xml? [content-type]
  (contains? RSS_MIME_TYPES
             (get-mime-type content-type)))


(defn close-body
  "
  Close the response body, if any. An IO error is ignored
  so it doesn't hide the reason why the body was rejected.
  "
  [{:keys [body]}]
  (when (instance? Closeable body)
    (try
      (.close ^Closeable body)
      (catch IOException _))))
